package sd.agent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Agente FALSO, só para testar enquanto não usam o programa "agent" fornecido.
 * Uso: java sd.agent.TestAgent <tipo> <porta> [atrasoMs]
 *
 * Responde a cada RPC com os inputs transformados em "<tipo>(<input>)".
 * Usa o mesmo formato assumido em sd.server.AgentCodec (writeUTF).
 */
public final class TestAgent {
    public static void main(String[] args) throws IOException {
        String type = args[0];
        int port = Integer.parseInt(args[1]);
        long delay = args.length > 2 ? Long.parseLong(args[2]) : 200;

        try (ServerSocket ss = new ServerSocket(port)) {
            System.out.println("Agente de teste " + type + " na porta " + port + " (atraso " + delay + " ms)");
            while (true) {
                Socket s = ss.accept();
                new Thread(() -> serve(s, type, delay)).start();
            }
        }
    }

    private static void serve(Socket s, String type, long delay) {
        try (s) {
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
            while (true) {
                int n = in.readInt();
                List<String> input = new ArrayList<>();
                for (int i = 0; i < n; i++) input.add(in.readUTF());
                if (delay > 0) Thread.sleep(delay);
                List<String> output = new ArrayList<>();
                for (String x : input) output.add(type + "(" + x + ")");
                out.writeInt(output.size());
                for (String x : output) out.writeUTF(x);
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            // ligação fechada
        }
    }
}
