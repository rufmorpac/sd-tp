package sd.server;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import sd.common.TaggedConnection;

/**
 * Fila de saída de UMA conexão de cliente, com a sua própria thread de escrita.
 *
 * Requisito do enunciado: nenhuma thread do servidor escreve em mais do que
 * um socket. Quem produz uma mensagem só a põe aqui (nunca bloqueia), e só
 * esta thread escreve no socket. Um cliente lento atrasa apenas a sua thread.
 *
 * A fila é limitada: se o cliente não consumir as respostas e a fila encher,
 * a conexão é fechada, para o coordenador não esgotar memória.
 * O lock desta classe é uma "folha": nunca adquire outros locks.
 */
final class Outbox implements Runnable {
    static final int MAX_PENDING = Integer.getInteger("outbox.max", 10_000);

    private final TaggedConnection conn;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final ArrayDeque<TaggedConnection.Frame> queue = new ArrayDeque<>();
    private boolean closed;

    Outbox(TaggedConnection conn) {
        this.conn = conn;
    }

    void send(int tag, byte[] data) {
        lock.lock();
        try {
            if (closed) return;
            if (queue.size() >= MAX_PENDING) {
                System.err.println("[coordenador] cliente não consome respostas: conexão fechada");
                closed = true;
                conn.closeQuietly();
                notEmpty.signal();
                return;
            }
            queue.addLast(new TaggedConnection.Frame(tag, data));
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    void close() {
        lock.lock();
        try {
            closed = true;
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void run() {
        try {
            while (true) {
                TaggedConnection.Frame f;
                lock.lock();
                try {
                    while (queue.isEmpty() && !closed) notEmpty.await();
                    if (closed) return;
                    f = queue.poll();
                } finally {
                    lock.unlock();
                }
                conn.send(f); // fora do lock
            }
        } catch (InterruptedException | IOException e) {
            close();
            conn.closeQuietly();
        }
    }
}
