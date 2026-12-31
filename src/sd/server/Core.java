package sd.server;

import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import sd.common.Graph;
import sd.common.Wire;

/**
 * Núcleo do coordenador: junta utilizadores, tokens, agentes e tarefas.
 * Não conhece sockets: comunica com a rede só através de TaskListener.
 *
 * Ordem global de locks (evita deadlock):
 *   Agents.rw -> TypeQueue.lock
 *   Institution.lock (só adquirido dentro de Tokens) -> Outbox.lock
 *   TaskRun.lock é sempre libertado antes de adquirir qualquer outro.
 * Nenhum lock é mantido durante I/O de rede.
 */
final class Core {
    final Users users;
    final Tokens tokens;
    final Agents agents;

    private final ReentrantLock idLock = new ReentrantLock();
    private int nextTaskId = 1;

    Core(Users users, Tokens tokens, Agents agents) {
        this.users = users;
        this.tokens = tokens;
        this.agents = agents;
        agents.setCore(this);
    }

    private int newTaskId() {
        idLock.lock();
        try {
            return nextTaskId++;
        } finally {
            idLock.unlock();
        }
    }

    /** Aceita a tarefa e põe a etapa de entrada a correr. Não bloqueia. */
    int submit(Account acc, Graph g, List<String> input, TaskListener l) throws CoordException {
        String err = g.validate();
        if (err != null) throw new CoordException("grafo inválido: " + err);
        for (String type : g.types())
            if (!agents.hasType(type)) throw new CoordException("não há agentes registados do tipo " + type);

        TaskRun task = new TaskRun(newTaskId(), acc, g, l);
        tokens.taskStarted(task);
        l.onAccepted(task.id); // antes de qualquer etapa, para chegar ao cliente primeiro
        agents.enqueue(task.entryStage(input));
        return task.id;
    }

    /** Chamado por um worker quando o agente devolve o resultado de uma etapa. */
    void stageDone(StageRun s, List<String> output) {
        List<StageRun> ready = s.task.complete(s.stageId, output);
        if (ready == null) {
            finish(s.task, output);
        } else {
            for (StageRun r : ready) agents.enqueue(r);
        }
    }

    private void finish(TaskRun task, List<String> output) {
        tokens.taskFinished(task);
        task.listener.onDone(task.id, output);
    }

    void newWindowClient(String name) throws CoordException {
        agents.enqueueFront(tokens.newWindow(users.account(name)));
    }

    void newWindowInstitution(String name) throws CoordException {
        agents.enqueueFront(tokens.newWindow(users.institution(name)));
    }

    /** Estado para o cliente: tarefas em curso e consumo face aos limites. */
    void status(Account a, Wire.Builder b) {
        Tokens.Status st = tokens.status(a); // copiado dentro do lock, serializado fora dele (guião 7)
        b.i(st.tasks.size());
        for (int[] t : st.tasks) b.i(t[0]).s(t[1] == 1 ? "bloqueada por tokens" : "em execução");
        b.i(st.used).i(tokens.LC).i(st.institutionUsed).i(tokens.LI).i(tokens.T);
    }
}
