package sd.server;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Formato do RPC com o programa "agent" fornecido:
 *   pedido:   int n; n strings
 *   resposta: int n; n strings
 *
 * Confirmado no agent.jar fornecido: pedido lido com readInt + readUTF,
 * resposta escrita com writeInt + writeUTF. Cada string fica por isso
 * limitada a 64 KB nesta ligação (limite do writeUTF).
 */
final class AgentCodec {
    private AgentCodec() {}

    static void writeRequest(DataOutputStream out, List<String> input) throws IOException {
        out.writeInt(input.size());
        for (String s : input) out.writeUTF(s);
        out.flush();
    }

    static List<String> readResponse(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0) throw new IOException("resposta do agente inválida: " + n);
        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(in.readUTF());
        return out;
    }
}
