package sd.client;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import sd.common.Graph;

/**
 * Interface de texto, só para testes e para a apresentação.
 * Uso: java sd.client.ClientUI [host] [porta]
 *
 * Cada "submit" corre numa thread própria: podem fazer-se outros pedidos
 * (status, outro submit, ...) enquanto se espera pelo resultado.
 */
public final class ClientUI {

    private static final String HELP = String.join("\n",
        "Comandos:",
        "  register <nome> <password> <instituição>",
        "  login <nome> <password>",
        "  submit <grafo> [input ...]     ex.: submit 1:A,2:B,3:C,4:A|1>2,1>3,2>4,3>4 x y",
        "  status",
        "  wait                           espera que terminem todas as tarefas submetidas",
        "  -- administrador --",
        "  addagent <tipo> <host> <porta> <máx>",
        "  removeagent <id>",
        "  window client <nome> | window inst <nome>",
        "  agents",
        "  help | quit");

    private static final ReentrantLock lock = new ReentrantLock();
    private static final Condition allDone = lock.newCondition();
    private static int running = 0;

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 12345;

        try (ClientLib lib = new ClientLib(host, port)) {
            System.out.println("Ligado a " + host + ":" + port + ". Escreva 'help'.");
            BufferedReader br = new BufferedReader(new InputStreamReader(System.in));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] w = line.split("\\s+");
                try {
                    if (!command(lib, w)) break;
                } catch (ServiceException e) {
                    System.out.println("ERRO: " + e.getMessage());
                } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                    System.out.println("Argumentos inválidos. Escreva 'help'.");
                } catch (IllegalArgumentException e) {
                    System.out.println("ERRO: " + e.getMessage());
                } catch (java.io.IOException e) {
                    System.out.println("Ligação ao coordenador perdida (" + e.getMessage() + ").");
                    return;
                }
            }
            waitAll();
        }
    }

    private static boolean command(ClientLib lib, String[] w) throws Exception {
        switch (w[0]) {
            case "help": System.out.println(HELP); return true;
            case "quit": return false;
            case "register":
                lib.register(w[1], w[2], w[3]);
                System.out.println("Registado.");
                return true;
            case "login":
                boolean admin = lib.login(w[1], w[2]);
                System.out.println(admin ? "Autenticado como administrador." : "Autenticado.");
                return true;
            case "submit": {
                Graph g = Graph.parse(w[1]);
                List<String> input = new ArrayList<>(Arrays.asList(w).subList(2, w.length));
                startSubmit(lib, g, input);
                return true;
            }
            case "status": {
                ClientLib.Status s = lib.status();
                System.out.println("Consumo: cliente " + s.used + "/" + s.limitClient
                    + ", instituição " + s.institutionUsed + "/" + s.limitInstitution
                    + " (" + s.tokensPerStage + " tokens por etapa)");
                if (s.tasks.isEmpty()) System.out.println("Sem tarefas em curso.");
                for (ClientLib.TaskInfo t : s.tasks) System.out.println("  tarefa " + t.id + ": " + t.state);
                return true;
            }
            case "wait": waitAll(); return true;
            case "addagent": {
                int id = lib.addAgent(w[1], w[2], Integer.parseInt(w[3]), Integer.parseInt(w[4]));
                System.out.println("Agente registado com id " + id + ".");
                return true;
            }
            case "removeagent":
                lib.removeAgent(Integer.parseInt(w[1]));
                System.out.println("Agente removido.");
                return true;
            case "window":
                if (w[1].equals("client")) lib.newWindowClient(w[2]);
                else if (w[1].equals("inst")) lib.newWindowInstitution(w[2]);
                else throw new IllegalArgumentException("use 'window client <nome>' ou 'window inst <nome>'");
                System.out.println("Nova janela iniciada.");
                return true;
            case "agents": {
                ClientLib.AdminStatus st = lib.adminStatus();
                if (st.agents.isEmpty()) System.out.println("Sem agentes registados.");
                for (ClientLib.AgentInfo a : st.agents)
                    System.out.println("  agente " + a.id + " [" + a.type + "] " + a.host + ":" + a.port
                        + " ocupado " + a.busy + "/" + a.max + (a.removing ? " (em remoção)" : ""));
                for (ClientLib.TypeInfo t : st.types)
                    System.out.println("  tipo " + t.type + ": " + t.agents + " agente(s), " + t.queued + " etapa(s) em fila");
                return true;
            }
            default:
                System.out.println("Comando desconhecido. Escreva 'help'.");
                return true;
        }
    }

    private static void startSubmit(ClientLib lib, Graph g, List<String> input) {
        lock.lock();
        try { running++; } finally { lock.unlock(); }
        Thread t = new Thread(() -> {
            int[] id = { -1 };
            try {
                List<String> out = lib.submit(g, input, new TaskObserver() {
                    public void accepted(int taskId) {
                        id[0] = taskId;
                        System.out.println("[tarefa " + taskId + "] aceite");
                    }
                    public void blocked(int taskId) {
                        System.out.println("[tarefa " + taskId + "] bloqueada por falta de tokens");
                    }
                    public void resumed(int taskId) {
                        System.out.println("[tarefa " + taskId + "] retomada");
                    }
                });
                System.out.println("[tarefa " + id[0] + "] resultado: " + out);
            } catch (ServiceException e) {
                System.out.println("[tarefa " + id[0] + "] ERRO: " + e.getMessage());
            } catch (Exception e) {
                System.out.println("[tarefa " + id[0] + "] falhou: " + e.getMessage());
            } finally {
                lock.lock();
                try {
                    if (--running == 0) allDone.signalAll();
                } finally {
                    lock.unlock();
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void waitAll() throws InterruptedException {
        lock.lock();
        try {
            while (running > 0) allDone.await();
        } finally {
            lock.unlock();
        }
    }
}
