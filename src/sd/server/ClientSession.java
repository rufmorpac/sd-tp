package sd.server;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.List;

import sd.common.Graph;
import sd.common.Protocol;
import sd.common.TaggedConnection;
import sd.common.Wire;

/**
 * Uma conexão de cliente: esta thread lê e trata os pedidos; a Outbox escreve.
 *
 * Os pedidos rápidos (login, submeter, estado) são tratados aqui mesmo: o
 * SUBMIT não bloqueia, só põe a etapa de entrada na fila. Os pedidos que podem
 * demorar (registar agente = abrir ligações; remover = esperar RPCs) correm
 * numa thread à parte, para não atrasarem os outros pedidos do mesmo cliente.
 */
final class ClientSession implements Runnable {
    private final TaggedConnection conn;
    private final Outbox outbox;
    private final Core core;
    private Account account; // só esta thread o altera (login)

    ClientSession(TaggedConnection conn, Core core) {
        this.conn = conn;
        this.outbox = new Outbox(conn);
        this.core = core;
    }

    @Override
    public void run() {
        Thread writer = new Thread(outbox, "writer");
        writer.setDaemon(true);
        writer.start();
        try {
            while (true) {
                TaggedConnection.Frame f = conn.receive();
                handle(f.tag, Wire.reader(f.data));
            }
        } catch (IOException e) {
            // cliente desligou-se
        } finally {
            outbox.close();
            conn.closeQuietly();
        }
    }

    private void handle(int tag, DataInputStream in) {
        int op;
        try {
            op = in.readInt();
        } catch (IOException e) {
            error(tag, "pedido vazio");
            return;
        }
        try {
            if (op != Protocol.REGISTER && op != Protocol.LOGIN && account == null) {
                if (op == Protocol.SUBMIT) submitError(tag, "não autenticado");
                else error(tag, "não autenticado");
                return;
            }
            switch (op) {
                case Protocol.REGISTER: {
                    core.users.register(Wire.readStr(in), Wire.readStr(in), Wire.readStr(in));
                    ok(tag, Wire.builder().i(Protocol.OK));
                    break;
                }
                case Protocol.LOGIN: {
                    account = core.users.login(Wire.readStr(in), Wire.readStr(in));
                    ok(tag, Wire.builder().i(Protocol.OK).b(account.admin));
                    break;
                }
                case Protocol.SUBMIT: {
                    Graph g = Graph.deserialize(in);
                    List<String> input = Wire.readList(in);
                    try {
                        core.submit(account, g, input, new Listener(tag));
                    } catch (CoordException e) {
                        submitError(tag, e.getMessage());
                    }
                    break;
                }
                case Protocol.STATUS: {
                    Wire.Builder b = Wire.builder().i(Protocol.OK);
                    core.status(account, b);
                    ok(tag, b);
                    break;
                }
                case Protocol.ADD_AGENT: {
                    requireAdmin();
                    String type = Wire.readStr(in), host = Wire.readStr(in);
                    int port = in.readInt(), max = in.readInt();
                    background(tag, () -> {
                        int id = core.agents.add(type, host, port, max);
                        return Wire.builder().i(Protocol.OK).i(id);
                    });
                    break;
                }
                case Protocol.REMOVE_AGENT: {
                    requireAdmin();
                    int id = in.readInt();
                    background(tag, () -> {
                        core.agents.remove(id);
                        return Wire.builder().i(Protocol.OK);
                    });
                    break;
                }
                case Protocol.NEW_WINDOW: {
                    requireAdmin();
                    int target = in.readInt();
                    String name = Wire.readStr(in);
                    if (target == Protocol.WINDOW_CLIENT) core.newWindowClient(name);
                    else if (target == Protocol.WINDOW_INSTITUTION) core.newWindowInstitution(name);
                    else throw new CoordException("alvo de janela inválido");
                    ok(tag, Wire.builder().i(Protocol.OK));
                    break;
                }
                case Protocol.ADMIN_STATUS: {
                    requireAdmin();
                    Wire.Builder b = Wire.builder().i(Protocol.OK);
                    core.agents.status(b);
                    ok(tag, b);
                    break;
                }
                default:
                    error(tag, "operação desconhecida: " + op);
            }
        } catch (CoordException e) {
            error(tag, e.getMessage());
        } catch (IOException e) {
            // pedido mal formado (faltam campos): responde com erro e continua
            if (op == Protocol.SUBMIT) submitError(tag, "pedido mal formado: " + e.getMessage());
            else error(tag, "pedido mal formado: " + e.getMessage());
        }
    }

    private void requireAdmin() throws CoordException {
        if (!account.admin) throw new CoordException("operação reservada ao administrador");
    }

    private interface Job {
        Wire.Builder run() throws CoordException, InterruptedException;
    }

    private void background(int tag, Job job) {
        Thread t = new Thread(() -> {
            try {
                ok(tag, job.run());
            } catch (CoordException e) {
                error(tag, e.getMessage());
            } catch (InterruptedException e) {
                error(tag, "interrompido");
            }
        }, "admin-op");
        t.setDaemon(true);
        t.start();
    }

    private void ok(int tag, Wire.Builder b) {
        outbox.send(tag, b.bytes());
    }

    private void error(int tag, String msg) {
        outbox.send(tag, Wire.builder().i(Protocol.ERR).s(msg).bytes());
    }

    private void submitError(int tag, String msg) {
        outbox.send(tag, Wire.builder().i(Protocol.EV_ERROR).i(-1).s(msg).bytes());
    }

    /** Liga os eventos de uma tarefa à tag do SUBMIT que a criou. */
    private final class Listener implements TaskListener {
        private final int tag;

        Listener(int tag) { this.tag = tag; }

        public void onAccepted(int id) { outbox.send(tag, Wire.builder().i(Protocol.EV_ACCEPTED).i(id).bytes()); }
        public void onBlocked(int id) { outbox.send(tag, Wire.builder().i(Protocol.EV_BLOCKED).i(id).bytes()); }
        public void onResumed(int id) { outbox.send(tag, Wire.builder().i(Protocol.EV_RESUMED).i(id).bytes()); }
        public void onDone(int id, List<String> out) {
            outbox.send(tag, Wire.builder().i(Protocol.EV_DONE).i(id).list(out).bytes());
        }
        public void onError(int id, String msg) {
            outbox.send(tag, Wire.builder().i(Protocol.EV_ERROR).i(id).s(msg).bytes());
        }
    }
}
