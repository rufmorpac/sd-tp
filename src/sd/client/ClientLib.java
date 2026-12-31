package sd.client;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import sd.common.Graph;
import sd.common.Protocol;
import sd.common.TaggedConnection;
import sd.common.Wire;

/**
 * Biblioteca do cliente: acesso ao serviço, independente da interface.
 *
 * Uma só conexão por cliente, partilhada por todas as threads através do
 * Demultiplexer. Cada pedido usa uma tag nova; um pedido demorado (submit)
 * não impede outras threads de fazer pedidos ao mesmo tempo.
 */
public class ClientLib implements AutoCloseable {

    public static final class TaskInfo {
        public final int id;
        public final String state;
        TaskInfo(int id, String state) { this.id = id; this.state = state; }
    }

    public static final class Status {
        public final List<TaskInfo> tasks = new ArrayList<>();
        public int used, limitClient, institutionUsed, limitInstitution, tokensPerStage;
    }

    public static final class AgentInfo {
        public int id, port, busy, max;
        public String type, host;
        public boolean removing;
    }

    public static final class TypeInfo {
        public String type;
        public int agents, queued;
    }

    public static final class AdminStatus {
        public final List<AgentInfo> agents = new ArrayList<>();
        public final List<TypeInfo> types = new ArrayList<>();
    }

    private final Demultiplexer demux;
    private final ReentrantLock tagLock = new ReentrantLock();
    private int lastTag = 0;

    public ClientLib(String host, int port) throws IOException {
        Socket s = new Socket(host, port);
        s.setTcpNoDelay(true);
        demux = new Demultiplexer(new TaggedConnection(s));
        demux.start();
    }

    private int newTag() {
        tagLock.lock();
        try {
            return ++lastTag;
        } finally {
            tagLock.unlock();
        }
    }

    /** Pedido com uma só resposta. Devolve o resto da resposta depois do OK. */
    private DataInputStream call(Wire.Builder req) throws IOException, InterruptedException, ServiceException {
        int tag = newTag();
        demux.send(tag, req.bytes());
        byte[] reply = demux.receive(tag);
        demux.done(tag);
        DataInputStream in = Wire.reader(reply);
        if (in.readInt() != Protocol.OK) throw new ServiceException(Wire.readStr(in));
        return in;
    }

    public void register(String name, String password, String institution)
            throws IOException, InterruptedException, ServiceException {
        call(Wire.builder().i(Protocol.REGISTER).s(name).s(password).s(institution));
    }

    /** Devolve true se a conta for de administrador. */
    public boolean login(String name, String password) throws IOException, InterruptedException, ServiceException {
        return call(Wire.builder().i(Protocol.LOGIN).s(name).s(password)).readBoolean();
    }

    /** Submete uma tarefa e bloqueia até ao resultado. Outras threads podem continuar a usar a biblioteca. */
    public List<String> submit(Graph g, List<String> input, TaskObserver obs)
            throws IOException, InterruptedException, ServiceException {
        if (obs == null) obs = new TaskObserver() { };
        Wire.Builder b = Wire.builder().i(Protocol.SUBMIT);
        g.serialize(b.out());
        b.list(input);
        int tag = newTag();
        demux.send(tag, b.bytes());
        try {
            while (true) {
                DataInputStream in = Wire.reader(demux.receive(tag));
                int ev = in.readInt();
                int id = in.readInt();
                switch (ev) {
                    case Protocol.EV_ACCEPTED: obs.accepted(id); break;
                    case Protocol.EV_BLOCKED: obs.blocked(id); break;
                    case Protocol.EV_RESUMED: obs.resumed(id); break;
                    case Protocol.EV_DONE: return Wire.readList(in);
                    case Protocol.EV_ERROR: throw new ServiceException(Wire.readStr(in));
                    default: throw new IOException("evento desconhecido: " + ev);
                }
            }
        } finally {
            demux.done(tag);
        }
    }

    public Status status() throws IOException, InterruptedException, ServiceException {
        DataInputStream in = call(Wire.builder().i(Protocol.STATUS));
        Status s = new Status();
        int n = in.readInt();
        for (int k = 0; k < n; k++) s.tasks.add(new TaskInfo(in.readInt(), Wire.readStr(in)));
        s.used = in.readInt();
        s.limitClient = in.readInt();
        s.institutionUsed = in.readInt();
        s.limitInstitution = in.readInt();
        s.tokensPerStage = in.readInt();
        return s;
    }

    // ---- Administrador ----

    public int addAgent(String type, String host, int port, int maxConcurrent)
            throws IOException, InterruptedException, ServiceException {
        return call(Wire.builder().i(Protocol.ADD_AGENT).s(type).s(host).i(port).i(maxConcurrent)).readInt();
    }

    /** Bloqueia até a remoção terminar (RPCs em curso concluídos). */
    public void removeAgent(int id) throws IOException, InterruptedException, ServiceException {
        call(Wire.builder().i(Protocol.REMOVE_AGENT).i(id));
    }

    public void newWindowClient(String name) throws IOException, InterruptedException, ServiceException {
        call(Wire.builder().i(Protocol.NEW_WINDOW).i(Protocol.WINDOW_CLIENT).s(name));
    }

    public void newWindowInstitution(String name) throws IOException, InterruptedException, ServiceException {
        call(Wire.builder().i(Protocol.NEW_WINDOW).i(Protocol.WINDOW_INSTITUTION).s(name));
    }

    public AdminStatus adminStatus() throws IOException, InterruptedException, ServiceException {
        DataInputStream in = call(Wire.builder().i(Protocol.ADMIN_STATUS));
        AdminStatus st = new AdminStatus();
        int n = in.readInt();
        for (int k = 0; k < n; k++) {
            AgentInfo a = new AgentInfo();
            a.id = in.readInt();
            a.type = Wire.readStr(in);
            a.host = Wire.readStr(in);
            a.port = in.readInt();
            a.busy = in.readInt();
            a.max = in.readInt();
            a.removing = in.readBoolean();
            st.agents.add(a);
        }
        int m = in.readInt();
        for (int k = 0; k < m; k++) {
            TypeInfo t = new TypeInfo();
            t.type = Wire.readStr(in);
            t.agents = in.readInt();
            t.queued = in.readInt();
            st.types.add(t);
        }
        return st;
    }

    @Override
    public void close() throws IOException {
        demux.close();
    }
}
