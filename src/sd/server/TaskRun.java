package sd.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import sd.common.Graph;

/**
 * Execução de uma tarefa (um grafo).
 *
 * Cada etapa tem um contador de dependências em falta. Quando uma etapa
 * termina, o seu output é acrescentado ao input das sucessoras e os
 * contadores são decrementados; as que chegam a zero ficam prontas.
 * O lock é por tarefa: tarefas diferentes nunca competem.
 */
final class TaskRun {
    final int id;
    final Account owner;
    final Graph graph;
    final TaskListener listener;

    private final ReentrantLock lock = new ReentrantLock();
    private final Map<Integer, Integer> missing = new HashMap<>();
    private final Map<Integer, List<String>> inputs = new HashMap<>();

    // Protegido por owner.institution.lock (é alterado pelo gestor de tokens).
    int blockedStages;

    TaskRun(int id, Account owner, Graph graph, TaskListener listener) {
        this.id = id;
        this.owner = owner;
        this.graph = graph;
        this.listener = listener;
        lock.lock();
        try {
            for (int s : graph.stageIds()) {
                missing.put(s, graph.predecessors(s).size());
                inputs.put(s, new ArrayList<>());
            }
        } finally {
            lock.unlock();
        }
    }

    StageRun entryStage(List<String> input) {
        int e = graph.entry();
        return new StageRun(this, e, graph.type(e), new ArrayList<>(input));
    }

    /**
     * Regista a conclusão de uma etapa.
     * Devolve as etapas que ficaram prontas, ou null se era a etapa de saída
     * (a tarefa terminou e o output é o resultado final).
     */
    List<StageRun> complete(int stageId, List<String> output) {
        lock.lock();
        try {
            if (stageId == graph.exit()) return null;
            List<StageRun> ready = new ArrayList<>();
            for (int s : graph.successors(stageId)) {
                List<String> in = inputs.get(s);
                in.addAll(output); // a ordem dos inputs não afeta o resultado
                int m = missing.get(s) - 1;
                missing.put(s, m);
                if (m == 0) {
                    ready.add(new StageRun(this, s, graph.type(s), in));
                    inputs.put(s, null); // libertar memória: a lista passou para a StageRun
                }
            }
            return ready;
        } finally {
            lock.unlock();
        }
    }
}
