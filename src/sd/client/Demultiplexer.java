package sd.client;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import sd.common.TaggedConnection;

/**
 * Permite várias threads do cliente partilharem uma só conexão (guião 8).
 *
 * Uma thread lê todas as mensagens e deposita cada uma na fila da sua tag;
 * receive(tag) bloqueia só a thread que espera por essa tag (uma condição
 * por tag: chegar uma mensagem acorda exatamente quem a espera).
 */
public class Demultiplexer implements AutoCloseable {
    private final TaggedConnection conn;
    private final ReentrantLock lock = new ReentrantLock();
    private final Map<Integer, Entry> entries = new HashMap<>();
    private IOException error;

    private final class Entry {
        final ArrayDeque<byte[]> queue = new ArrayDeque<>();
        final Condition cond = lock.newCondition();
    }

    public Demultiplexer(TaggedConnection conn) {
        this.conn = conn;
    }

    // Requer lock.
    private Entry entry(int tag) {
        Entry e = entries.get(tag);
        if (e == null) {
            e = new Entry();
            entries.put(tag, e);
        }
        return e;
    }

    public void start() {
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    TaggedConnection.Frame f = conn.receive();
                    lock.lock();
                    try {
                        Entry e = entry(f.tag);
                        e.queue.add(f.data);
                        e.cond.signal();
                    } finally {
                        lock.unlock();
                    }
                }
            } catch (Throwable ex) {
                // Qualquer falha da thread de leitura (ligação caída, frame inválida,
                // falta de memória...) tem de acordar quem espera: sem esta thread,
                // as outras ficariam bloqueadas para sempre.
                lock.lock();
                try {
                    error = ex instanceof IOException ? (IOException) ex : new IOException(ex.toString(), ex);
                    for (Entry e : entries.values()) e.cond.signalAll();
                } finally {
                    lock.unlock();
                }
            }
        }, "demultiplexer");
        t.setDaemon(true);
        t.start();
    }

    public void send(int tag, byte[] data) throws IOException {
        conn.send(tag, data);
    }

    public byte[] receive(int tag) throws IOException, InterruptedException {
        lock.lock();
        try {
            Entry e = entry(tag);
            while (e.queue.isEmpty() && error == null) e.cond.await();
            if (!e.queue.isEmpty()) return e.queue.poll();
            throw new IOException("conexão terminada (" + error + ")", error);
        } finally {
            lock.unlock();
        }
    }

    /** A thread já não espera mais mensagens desta tag. */
    public void done(int tag) {
        lock.lock();
        try {
            Entry e = entries.get(tag);
            if (e != null && e.queue.isEmpty()) entries.remove(tag);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() throws IOException {
        conn.close();
    }
}
