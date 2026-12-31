package sd.common;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Grafo de execução de uma tarefa: etapas (id -> tipo) e arestas (dependências).
 *
 * Construído por uma só thread e depois só lido; por isso não tem locks.
 * O coordenador publica-o às outras threads através do lock da TaskRun.
 *
 * Serialização:
 *   int nEtapas;  por etapa: int id, str tipo
 *   int nArestas; por aresta: int origem, int destino
 *   int idEntrada; int idSaida
 */
public final class Graph {
    private final Map<Integer, String> stages = new LinkedHashMap<>();
    private final Map<Integer, List<Integer>> succ = new HashMap<>();
    private final Map<Integer, List<Integer>> pred = new HashMap<>();
    private final List<int[]> edges = new ArrayList<>();
    private int entry = -1;
    private int exit = -1;

    public void addStage(int id, String type) {
        if (stages.containsKey(id)) throw new IllegalArgumentException("etapa repetida: " + id);
        stages.put(id, type);
        succ.put(id, new ArrayList<>());
        pred.put(id, new ArrayList<>());
    }

    public void addEdge(int from, int to) {
        if (!stages.containsKey(from) || !stages.containsKey(to))
            throw new IllegalArgumentException("aresta com etapa inexistente: " + from + ">" + to);
        if (from == to) throw new IllegalArgumentException("aresta de uma etapa para si própria: " + from);
        if (succ.get(from).contains(to)) throw new IllegalArgumentException("aresta repetida: " + from + ">" + to);
        succ.get(from).add(to);
        pred.get(to).add(from);
        edges.add(new int[] { from, to });
    }

    public void setEntry(int id) { this.entry = id; }
    public void setExit(int id) { this.exit = id; }

    public int entry() { return entry; }
    public int exit() { return exit; }
    public Set<Integer> stageIds() { return Collections.unmodifiableSet(stages.keySet()); }
    public String type(int id) { return stages.get(id); }
    public List<Integer> successors(int id) { return Collections.unmodifiableList(succ.get(id)); }
    public List<Integer> predecessors(int id) { return Collections.unmodifiableList(pred.get(id)); }
    public int size() { return stages.size(); }

    public Set<String> types() { return new LinkedHashSet<>(stages.values()); }

    /**
     * Devolve null se o grafo for válido, ou a descrição do problema.
     * Válido = acíclico, a entrada é a única etapa sem predecessores e a saída
     * a única sem sucessores. Num grafo acíclico isto garante que todas as
     * etapas são alcançáveis a partir da entrada e chegam à saída.
     */
    public String validate() {
        if (stages.isEmpty()) return "grafo vazio";
        if (!stages.containsKey(entry)) return "etapa de entrada inexistente";
        if (!stages.containsKey(exit)) return "etapa de saída inexistente";
        for (int id : stages.keySet()) {
            if (stages.get(id) == null || stages.get(id).isEmpty()) return "etapa " + id + " sem tipo";
            if (pred.get(id).isEmpty() && id != entry) return "etapa " + id + " sem dependências não é a entrada";
            if (succ.get(id).isEmpty() && id != exit) return "etapa " + id + " sem sucessores não é a saída";
        }
        if (!pred.get(entry).isEmpty()) return "a etapa de entrada não pode ter dependências";
        if (!succ.get(exit).isEmpty()) return "a etapa de saída não pode ter sucessores";

        // Ordenação topológica (Kahn): se não visitar todas as etapas, há um ciclo.
        Map<Integer, Integer> missing = new HashMap<>();
        for (int id : stages.keySet()) missing.put(id, pred.get(id).size());
        ArrayDeque<Integer> ready = new ArrayDeque<>();
        ready.add(entry);
        int visited = 0;
        while (!ready.isEmpty()) {
            int id = ready.poll();
            visited++;
            for (int s : succ.get(id)) {
                int m = missing.get(s) - 1;
                missing.put(s, m);
                if (m == 0) ready.add(s);
            }
        }
        if (visited != stages.size()) return "o grafo tem ciclos";
        return null;
    }

    public void serialize(DataOutputStream out) throws IOException {
        out.writeInt(stages.size());
        for (Map.Entry<Integer, String> e : stages.entrySet()) {
            out.writeInt(e.getKey());
            Wire.writeStr(out, e.getValue());
        }
        out.writeInt(edges.size());
        for (int[] e : edges) {
            out.writeInt(e[0]);
            out.writeInt(e[1]);
        }
        out.writeInt(entry);
        out.writeInt(exit);
    }

    public static Graph deserialize(DataInputStream in) throws IOException {
        Graph g = new Graph();
        try {
            int n = in.readInt();
            if (n < 0 || n > 100_000) throw new IOException("número de etapas inválido: " + n);
            for (int i = 0; i < n; i++) {
                int id = in.readInt();
                g.addStage(id, Wire.readStr(in));
            }
            int m = in.readInt();
            if (m < 0 || m > 1_000_000) throw new IOException("número de arestas inválido: " + m);
            for (int i = 0; i < m; i++) {
                int from = in.readInt();
                int to = in.readInt();
                g.addEdge(from, to);
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("grafo inválido: " + e.getMessage());
        }
        g.entry = in.readInt();
        g.exit = in.readInt();
        return g;
    }

    /**
     * Lê um grafo em texto, para a interface do utilizador:
     *   "1:A,2:B,3:C,4:A|1>2,1>3,2>4,3>4"
     * A entrada e a saída são deduzidas (única etapa sem predecessores / sem sucessores).
     */
    public static Graph parse(String text) {
        Graph g = new Graph();
        String[] parts = text.trim().split("\\|", -1);
        for (String st : parts[0].split(",")) {
            String[] kv = st.trim().split(":");
            if (kv.length != 2) throw new IllegalArgumentException("etapa mal escrita: " + st);
            g.addStage(Integer.parseInt(kv[0].trim()), kv[1].trim());
        }
        if (parts.length > 1 && !parts[1].trim().isEmpty()) {
            for (String ed : parts[1].split(",")) {
                String[] ft = ed.trim().split(">");
                if (ft.length != 2) throw new IllegalArgumentException("aresta mal escrita: " + ed);
                g.addEdge(Integer.parseInt(ft[0].trim()), Integer.parseInt(ft[1].trim()));
            }
        }
        for (int id : g.stages.keySet()) {
            if (g.pred.get(id).isEmpty()) {
                if (g.entry != -1) throw new IllegalArgumentException("mais de uma etapa de entrada");
                g.entry = id;
            }
            if (g.succ.get(id).isEmpty()) {
                if (g.exit != -1) throw new IllegalArgumentException("mais de uma etapa de saída");
                g.exit = id;
            }
        }
        return g;
    }
}
