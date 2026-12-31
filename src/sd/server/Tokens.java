package sd.server;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Limites de execução (tokens) e tarefas em curso de cada cliente.
 *
 * Tal como o Registo do guião 6, esta classe é o ÚNICO sítio que adquire o
 * lock de uma instituição: o resto do coordenador só chama os seus métodos.
 * O lock protege a instituição e as contas dela ao mesmo tempo, porque cada
 * etapa tem de verificar e descontar os dois limites juntos.
 *
 * Os tokens de uma etapa são cobrados quando um worker a vai enviar para um
 * agente (não quando fica pronta): só gasta quem executa mesmo.
 * Uma etapa sem tokens não fica numa thread à espera: vai para a lista
 * "parked" da instituição, e o worker passa logo à etapa seguinte.
 * Uma nova janela volta a verificar as etapas paradas, por ordem de chegada.
 */
final class Tokens {
    final int T;  // tokens por etapa
    final int LC; // limite por cliente
    final int LI; // limite por instituição

    Tokens(int t, int lc, int li) {
        this.T = t;
        this.LC = lc;
        this.LI = li;
    }

    /** Fotografia do estado de um cliente, tirada dentro do lock e lida fora dele. */
    static final class Status {
        final List<int[]> tasks = new ArrayList<>(); // {taskId, 1 se bloqueada}
        int used, institutionUsed;
    }

    void taskStarted(TaskRun t) {
        Institution i = t.owner.institution;
        i.lock.lock();
        try {
            t.owner.tasks.put(t.id, t);
        } finally {
            i.lock.unlock();
        }
    }

    void taskFinished(TaskRun t) {
        Institution i = t.owner.institution;
        i.lock.lock();
        try {
            t.owner.tasks.remove(t.id);
        } finally {
            i.lock.unlock();
        }
    }

    Status status(Account a) {
        Institution i = a.institution;
        Status st = new Status();
        i.lock.lock();
        try {
            for (TaskRun t : a.tasks.values()) st.tasks.add(new int[] { t.id, t.blockedStages > 0 ? 1 : 0 });
            st.used = a.used;
            st.institutionUsed = i.used;
        } finally {
            i.lock.unlock();
        }
        return st;
    }

    /** Cobra os tokens da etapa, ou deixa-a parada e devolve false. */
    boolean tryConsume(StageRun s) {
        Account a = s.task.owner;
        Institution i = a.institution;
        i.lock.lock();
        try {
            if (fits(a, i)) {
                charge(a, i, s);
                return true;
            }
            i.parked.addLast(s);
            if (s.task.blockedStages++ == 0) s.task.listener.onBlocked(s.task.id);
            return false;
        } finally {
            i.lock.unlock();
        }
    }

    /** Nova janela para um cliente. Devolve as etapas que voltaram a poder executar. */
    List<StageRun> newWindow(Account a) {
        Institution i = a.institution;
        i.lock.lock();
        try {
            a.used = 0;
            return releaseParked(i);
        } finally {
            i.lock.unlock();
        }
    }

    /** Nova janela para uma instituição. Devolve as etapas que voltaram a poder executar. */
    List<StageRun> newWindow(Institution i) {
        i.lock.lock();
        try {
            i.used = 0;
            return releaseParked(i);
        } finally {
            i.lock.unlock();
        }
    }

    // Requer i.lock. Percorre as paradas por ordem de chegada e liberta as que agora cabem.
    private List<StageRun> releaseParked(Institution i) {
        List<StageRun> admitted = new ArrayList<>();
        Iterator<StageRun> it = i.parked.iterator();
        while (it.hasNext()) {
            StageRun s = it.next();
            Account a = s.task.owner;
            if (fits(a, i)) {
                it.remove();
                charge(a, i, s);
                admitted.add(s);
                if (--s.task.blockedStages == 0) s.task.listener.onResumed(s.task.id);
            }
        }
        return admitted;
    }

    private boolean fits(Account a, Institution i) {
        return a.used + T <= LC && i.used + T <= LI;
    }

    private void charge(Account a, Institution i, StageRun s) {
        a.used += T;
        i.used += T;
        s.tokensPaid = true;
    }
}
