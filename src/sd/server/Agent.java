package sd.server;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Um agente registado. Tem max conexões, cada uma servida por um AgentWorker.
 */
final class Agent {
    final int id;
    final String type;
    final String host;
    final int port;
    final int max;
    final TypeQueue queue;

    // Protegido pelo lock da TypeQueue do seu tipo.
    boolean removing;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition allGone = lock.newCondition();
    private int live; // workers ainda a correr
    private int busy; // RPCs em curso

    Agent(int id, String type, String host, int port, int max, TypeQueue queue) {
        this.id = id;
        this.type = type;
        this.host = host;
        this.port = port;
        this.max = max;
        this.queue = queue;
        this.live = max;
    }

    void busyInc() {
        lock.lock();
        try { busy++; } finally { lock.unlock(); }
    }

    void busyDec() {
        lock.lock();
        try { busy--; } finally { lock.unlock(); }
    }

    /** Um worker terminou. Devolve true se era o último. */
    boolean workerExited() {
        lock.lock();
        try {
            live--;
            if (live == 0) allGone.signalAll();
            return live == 0;
        } finally {
            lock.unlock();
        }
    }

    void awaitAllGone() throws InterruptedException {
        lock.lock();
        try {
            while (live > 0) allGone.await();
        } finally {
            lock.unlock();
        }
    }

    int[] counts() { // {busy, live}
        lock.lock();
        try { return new int[] { busy, live }; } finally { lock.unlock(); }
    }
}
