package sd.common;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Conexão com mensagens delimitadas e etiquetadas (guião 8).
 * Formato de cada frame: [int tag][int tamanho][bytes].
 *
 * Envio e receção têm locks independentes: uma thread pode estar a ler
 * enquanto outra escreve, mas duas escritas nunca se misturam.
 */
public class TaggedConnection implements AutoCloseable {

    public static final int MAX_FRAME = 64 * 1024 * 1024; // limita a memória que uma frame inválida pode pedir

    public static class Frame {
        public final int tag;
        public final byte[] data;

        public Frame(int tag, byte[] data) {
            this.tag = tag;
            this.data = data;
        }
    }

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final ReentrantLock sendLock = new ReentrantLock();
    private final ReentrantLock recvLock = new ReentrantLock();

    public TaggedConnection(Socket socket) throws IOException {
        this.socket = socket;
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    public void send(Frame frame) throws IOException {
        send(frame.tag, frame.data);
    }

    public void send(int tag, byte[] data) throws IOException {
        sendLock.lock();
        try {
            out.writeInt(tag);
            out.writeInt(data.length);
            out.write(data);
            out.flush();
        } finally {
            sendLock.unlock();
        }
    }

    public Frame receive() throws IOException {
        recvLock.lock();
        try {
            int tag = in.readInt();
            int n = in.readInt();
            if (n < 0 || n > MAX_FRAME) throw new IOException("frame com tamanho inválido: " + n);
            byte[] data = new byte[n];
            in.readFully(data);
            return new Frame(tag, data);
        } finally {
            recvLock.unlock();
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    public void closeQuietly() {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
