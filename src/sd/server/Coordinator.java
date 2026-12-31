package sd.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

import sd.common.TaggedConnection;

/**
 * Programa do servidor de coordenação.
 *
 * Uso: java sd.server.Coordinator [porta] [T] [L_C] [L_I]
 *   T   = tokens consumidos por etapa        (por omissão 1)
 *   L_C = limite por cliente por janela      (por omissão 100)
 *   L_I = limite por instituição por janela  (por omissão 1000)
 * Conta de administrador: admin / admin
 */
public final class Coordinator {
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 12345;
        int t = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        int lc = args.length > 2 ? Integer.parseInt(args[2]) : 100;
        int li = args.length > 3 ? Integer.parseInt(args[3]) : 1000;

        Core core = new Core(new Users("admin", "admin"), new Tokens(t, lc, li), new Agents());

        try (ServerSocket ss = new ServerSocket(port)) {
            System.out.println("Coordenador na porta " + port + " (T=" + t + ", L_C=" + lc + ", L_I=" + li + ")");
            while (true) {
                Socket s = ss.accept();
                // Um problema com UM cliente (ligação que cai logo ao abrir) não pode
                // derrubar o servidor: trata-se aqui e continua-se a aceitar os outros.
                try {
                    s.setTcpNoDelay(true);
                    new Thread(new ClientSession(new TaggedConnection(s), core), "client").start();
                } catch (IOException e) {
                    System.err.println("[coordenador] falha ao aceitar cliente: " + e);
                    try { s.close(); } catch (IOException ignored) { }
                }
            }
        }
    }
}
