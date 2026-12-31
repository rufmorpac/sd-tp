package sd.server;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fila FIFO de etapas prontas de um tipo, partilhada pelos workers de todos os
 * agentes desse tipo.
 *
 * Um lock e uma condição por tipo: pôr uma etapa do tipo "B" acorda
 * exatamente um worker de "B" (signal) e nunca acorda workers de outros tipos.
 */
final class TypeQueue {
    final String type;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final ArrayDeque<StageRun> queue = new ArrayDeque<>();
    private int agents; // agentes registados e ativos deste tipo

    TypeQueue(String type) {
        this.type = type;
    }

    void put(StageRun s) {
        lock.lock();
        try {
            queue.addLast(s);
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    /** Põe etapas à frente da fila, mantendo a ordem entre elas (etapas retomadas ou a repetir). */
    void putFront(List<StageRun> list) {
        lock.lock();
        try {
            for (int k = list.size() - 1; k >= 0; k--) {
                queue.addFirst(list.get(k));
                notEmpty.signal();
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Bloqueia até haver uma etapa ou o agente estar a ser removido (devolve null).
     * Um worker que sai por remoção passa o sinal a outro se houver trabalho,
     * para não se perder o signal que o acordou.
     */
    StageRun take(Agent a) throws InterruptedException {
        lock.lock();
        try {
            while (queue.isEmpty() && !a.removing) notEmpty.await();
            if (a.removing) {
                if (!queue.isEmpty()) notEmpty.signal();
                return null;
            }
            return queue.poll();
        } finally {
            lock.unlock();
        }
    }

    void addAgent() {
        lock.lock();
        try {
            agents++;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Marca o agente como em remoção e acorda os seus workers parados.
     * Devolve false se já estava em remoção (verificar e marcar no mesmo lock,
     * como o fecharConta do guião 3: dois pedidos não podem ambos "ganhar").
     */
    boolean startRemoval(Agent a) {
        lock.lock();
        try {
            if (a.removing) return false;
            a.removing = true;
            agents--;
            // Raro (só na remoção): acorda todos para os workers deste agente saírem.
            notEmpty.signalAll();
            return true;
        } finally {
            lock.unlock();
        }
    }

    boolean hasAgents() {
        lock.lock();
        try {
            return agents > 0;
        } finally {
            lock.unlock();
        }
    }

    boolean isRemoving(Agent a) {
        lock.lock();
        try {
            return a.removing;
        } finally {
            lock.unlock();
        }
    }

    int[] counts() { // {agentes, etapas em fila}
        lock.lock();
        try {
            return new int[] { agents, queue.size() };
        } finally {
            lock.unlock();
        }
    }
}
