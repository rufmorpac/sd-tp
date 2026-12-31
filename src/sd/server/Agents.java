package sd.server;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Registo de agentes e das filas por tipo.
 *
 * Lock de leitura/escrita: pôr etapas nas filas (muito frequente) só lê o
 * mapa de tipos; registar ou remover agentes (raro) escreve.
 * Ordem de locks: Agents.rw -> TypeQueue.lock (nunca ao contrário).
 */
final class Agents {
    private static final int CONNECT_TIMEOUT_MS = 5000;

    private final ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
    private final Map<String, TypeQueue> types = new HashMap<>();
    private final Map<Integer, Agent> agents = new TreeMap<>();
    private int nextId = 1;

    private Core core; // definido pelo Core depois de construído

    void setCore(Core core) { this.core = core; }

    private TypeQueue queue(String type) {
        rw.readLock().lock();
        try {
            return types.get(type);
        } finally {
            rw.readLock().unlock();
        }
    }

    boolean hasType(String type) {
        TypeQueue q = queue(type);
        return q != null && q.hasAgents();
    }

    void enqueue(StageRun s) {
        queue(s.type).put(s); // existe: a submissão verificou que o tipo tinha agentes
    }

    void enqueueFront(List<StageRun> list) {
        Map<String, List<StageRun>> byType = new LinkedHashMap<>();
        for (StageRun s : list) byType.computeIfAbsent(s.type, k -> new ArrayList<>()).add(s);
        for (Map.Entry<String, List<StageRun>> e : byType.entrySet()) queue(e.getKey()).putFront(e.getValue());
    }

    /** Liga-se ao agente (max conexões), regista-o e arranca os workers. */
    int add(String type, String host, int port, int max) throws CoordException {
        if (max <= 0) throw new CoordException("o número máximo de etapas tem de ser positivo");
        if (type.isEmpty()) throw new CoordException("tipo vazio");
        // Ligações abertas fora de qualquer lock (podem demorar).
        List<Socket> sockets = new ArrayList<>();
        try {
            for (int k = 0; k < max; k++) {
                Socket s = new Socket();
                sockets.add(s);
                s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                s.setTcpNoDelay(true);
            }
        } catch (IOException e) {
            for (Socket s : sockets) try { s.close(); } catch (IOException ignored) { }
            throw new CoordException("não foi possível ligar ao agente " + host + ":" + port + " (" + e.getMessage() + ")");
        }

        Agent a;
        rw.writeLock().lock();
        try {
            TypeQueue q = types.get(type);
            if (q == null) {
                q = new TypeQueue(type);
                types.put(type, q);
            }
            a = new Agent(nextId++, type, host, port, max, q);
            agents.put(a.id, a);
            q.addAgent();
        } finally {
            rw.writeLock().unlock();
        }
        for (int k = 0; k < max; k++) {
            Thread t = new Thread(new AgentWorker(core, a, sockets.get(k)), "agent-" + a.id + "-" + k);
            t.setDaemon(true);
            t.start();
        }
        return a.id;
    }

    /**
     * Remove um agente: deixa de receber etapas novas e só termina depois de
     * acabarem os RPCs em curso.
     */
    void remove(int id) throws CoordException, InterruptedException {
        Agent a;
        rw.readLock().lock();
        try {
            a = agents.get(id);
        } finally {
            rw.readLock().unlock();
        }
        if (a == null) throw new CoordException("agente inexistente: " + id);
        if (!a.queue.startRemoval(a)) throw new CoordException("agente já está a ser removido: " + id);
        a.awaitAllGone();
        forget(a);
    }

    /** Chamado por cada worker ao terminar (remoção ou falha da ligação). */
    void workerExited(Agent a) {
        if (a.workerExited()) {
            a.queue.startRemoval(a); // se todas as ligações falharam, o agente deixa de contar
            forget(a);
        }
    }

    private void forget(Agent a) {
        rw.writeLock().lock();
        try {
            agents.remove(a.id);
        } finally {
            rw.writeLock().unlock();
        }
    }

    /** Escreve o estado para o administrador. */
    void status(sd.common.Wire.Builder b) {
        List<Agent> as;
        List<TypeQueue> qs;
        rw.readLock().lock();
        try {
            as = new ArrayList<>(agents.values());
            qs = new ArrayList<>(types.values());
        } finally {
            rw.readLock().unlock();
        }
        b.i(as.size());
        for (Agent a : as) {
            int[] c = a.counts();
            b.i(a.id).s(a.type).s(a.host).i(a.port).i(c[0]).i(a.max).b(a.queue.isRemoving(a));
        }
        b.i(qs.size());
        for (TypeQueue q : qs) {
            int[] c = q.counts();
            b.s(q.type).i(c[0]).i(c[1]);
        }
    }
}
