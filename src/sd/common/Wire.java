package sd.common;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Serialização partilhada por cliente e coordenador.
 *
 * Strings: int tamanho + bytes UTF-8 (sem o limite de 64 KB do writeUTF).
 * Listas:  int n + n strings.
 */
public final class Wire {
    private Wire() {}

    public static final int MAX_STRING = 64 * 1024 * 1024; // proteção contra tamanhos absurdos
    public static final int MAX_LIST = 10_000_000;

    public static void writeStr(DataOutputStream out, String s) throws IOException {
        byte[] b = s.getBytes("UTF-8");
        out.writeInt(b.length);
        out.write(b);
    }

    public static String readStr(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > MAX_STRING) throw new IOException("tamanho de string inválido: " + n);
        byte[] b = new byte[n];
        in.readFully(b);
        return new String(b, "UTF-8");
    }

    public static void writeList(DataOutputStream out, List<String> l) throws IOException {
        out.writeInt(l.size());
        for (String s : l) writeStr(out, s);
    }

    public static List<String> readList(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > MAX_LIST) throw new IOException("tamanho de lista inválido: " + n);
        List<String> l = new ArrayList<>(Math.min(n, 1024));
        for (int i = 0; i < n; i++) l.add(readStr(in));
        return l;
    }

    /** Construtor de mensagens em memória: escreve-se em out() e obtém-se o byte[] no fim. */
    public static final class Builder {
        private final ByteArrayOutputStream bos = new ByteArrayOutputStream();
        private final DataOutputStream out = new DataOutputStream(bos);

        public DataOutputStream out() { return out; }

        public Builder i(int v) {
            try { out.writeInt(v); } catch (IOException e) { throw new IllegalStateException(e); }
            return this;
        }

        public Builder b(boolean v) {
            try { out.writeBoolean(v); } catch (IOException e) { throw new IllegalStateException(e); }
            return this;
        }

        public Builder s(String v) {
            try { writeStr(out, v); } catch (IOException e) { throw new IllegalStateException(e); }
            return this;
        }

        public Builder list(List<String> v) {
            try { writeList(out, v); } catch (IOException e) { throw new IllegalStateException(e); }
            return this;
        }

        public byte[] bytes() {
            try { out.flush(); } catch (IOException e) { throw new IllegalStateException(e); }
            return bos.toByteArray();
        }
    }

    public static Builder builder() { return new Builder(); }

    public static DataInputStream reader(byte[] data) {
        return new DataInputStream(new ByteArrayInputStream(data));
    }
}
