package sd.bench;

import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import sd.client.ClientLib;
import sd.client.ServiceException;
import sd.common.Graph;
import sd.common.Protocol;
import sd.common.TaggedConnection;
import sd.common.Wire;

/**
 * Testes de desempenho e robustez (para o relatório).
 *
 *   java sd.bench.Bench load <host> <porta> <clientes> <tarefasPorCliente> <threadsPorCliente> <grafo>
 *     Cada cliente tem uma conexão e várias threads a submeter tarefas.
 *     Mede débito (tarefas/s) e latência (média e p95).
 *
 *   java sd.bench.Bench slow <host> <porta> <pedidos> [grafo]
 *     Cliente "lento": submete pedidos e nunca lê as respostas.
 *     Serve para mostrar que o coordenador continua a servir os outros.
 */
public final class Bench {
    private static final ReentrantLock lock = new ReentrantLock();
    private static final List<Long> latencies = new ArrayList<>();
    private static int errors = 0;

    public static void main(String[] args) throws Exception {
        if (args[0].equals("load")) load(args);
        else if (args[0].equals("slow")) slow(args);
        else System.out.println("modo desconhecido: " + args[0]);
    }

    private static void load(String[] a) throws Exception {
        String host = a[1];
        int port = Integer.parseInt(a[2]);
        int clients = Integer.parseInt(a[3]);
        int tasks = Integer.parseInt(a[4]);
        int threads = Integer.parseInt(a[5]);
        Graph g = Graph.parse(a[6]);

        List<ClientLib> libs = new ArrayList<>();
        for (int c = 0; c < clients; c++) {
            ClientLib lib = new ClientLib(host, port);
            String user = "bench" + c;
            try { lib.register(user, "x", "bench"); } catch (ServiceException e) { /* já existe */ }
            lib.login(user, "x");
            libs.add(lib);
        }

        List<Thread> ts = new ArrayList<>();
        long start = System.nanoTime();
        for (ClientLib lib : libs) {
            for (int t = 0; t < threads; t++) {
                int share = tasks / threads + (t < tasks % threads ? 1 : 0);
                Thread th = new Thread(() -> {
                    List<Long> mine = new ArrayList<>();
                    int err = 0;
                    for (int k = 0; k < share; k++) {
                        long t0 = System.nanoTime();
                        try {
                            lib.submit(g, List.of("in" + k), null);
                            mine.add(System.nanoTime() - t0);
                        } catch (Exception e) {
                            err++;
                        }
                    }
                    lock.lock();
                    try {
                        latencies.addAll(mine);
                        errors += err;
                    } finally {
                        lock.unlock();
                    }
                });
                ts.add(th);
                th.start();
            }
        }
        for (Thread th : ts) th.join();
        double secs = (System.nanoTime() - start) / 1e9;
        for (ClientLib lib : libs) lib.close();

        Collections.sort(latencies);
        int n = latencies.size();
        double avg = 0;
        for (long l : latencies) avg += l;
        avg = n == 0 ? 0 : avg / n / 1e6;
        double p95 = n == 0 ? 0 : latencies.get(Math.min(n - 1, (int) Math.ceil(0.95 * n) - 1)) / 1e6;
        System.out.printf("clientes=%d threads/cliente=%d tarefas=%d erros=%d tempo=%.2fs débito=%.1f tarefas/s latência média=%.1fms p95=%.1fms%n",
            clients, threads, n, errors, secs, n / secs, avg, p95);
    }

    private static void slow(String[] a) throws Exception {
        String host = a[1];
        int port = Integer.parseInt(a[2]);
        int requests = Integer.parseInt(a[3]);
        Socket s = new Socket(host, port);
        TaggedConnection conn = new TaggedConnection(s);
        conn.send(1, Wire.builder().i(Protocol.REGISTER).s("lento").s("x").s("bench").bytes());
        conn.send(2, Wire.builder().i(Protocol.LOGIN).s("lento").s("x").bytes());
        Graph g = Graph.parse(a.length > 4 ? a[4] : "1:A");
        int sent = 0;
        try {
            for (int k = 0; k < requests; k++) {
                Wire.Builder b = Wire.builder().i(Protocol.SUBMIT);
                g.serialize(b.out());
                b.list(List.of("x"));
                conn.send(100 + k, b.bytes());
                sent++;
            }
            System.out.println("cliente lento: enviou " + sent + " pedidos sem ler respostas; a dormir 30 s");
            Thread.sleep(30_000);
        } catch (Exception e) {
            System.out.println("cliente lento: ligação fechada pelo coordenador depois de " + sent + " pedidos (" + e.getMessage() + ")");
        }
        conn.closeQuietly();
    }
}
