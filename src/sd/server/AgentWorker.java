package sd.server;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Collections;
import java.util.List;

/**
 * Thread associada a UMA conexão com um agente (um agente com máximo N tem N).
 *
 *   repete:
 *     tira a próxima etapa da fila do seu tipo   (await na condição do tipo)
 *     cobra os tokens; se não houver, a etapa fica parada e passa à seguinte
 *     faz o RPC ao agente                         (sem nenhum lock preso)
 *     avisa o núcleo que a etapa terminou
 *
 * O número total de threads de execução é fixo (soma das capacidades dos
 * agentes), independentemente do número de clientes e de etapas à espera.
 */
final class AgentWorker implements Runnable {
    private final Core core;
    private final Agent agent;
    private final Socket socket;

    AgentWorker(Core core, Agent agent, Socket socket) {
        this.core = core;
        this.agent = agent;
        this.socket = socket;
    }

    @Override
    public void run() {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            while (true) {
                StageRun s = agent.queue.take(agent);
                if (s == null) break; // agente em remoção e sem RPC em curso
                if (!s.tokensPaid && !core.tokens.tryConsume(s)) continue; // ficou parada

                List<String> output;
                agent.busyInc();
                try {
                    AgentCodec.writeRequest(out, s.input);
                    output = AgentCodec.readResponse(in);
                } catch (IOException e) {
                    // Falha a meio do RPC: não sabemos se o agente executou. Como os
                    // agentes não têm estado, repetir noutro agente é seguro
                    // (semântica at-least-once). Os tokens já pagos não são cobrados de novo.
                    agent.queue.putFront(Collections.singletonList(s));
                    System.err.println("[coordenador] agente " + agent.id + " falhou (" + e + ")");
                    break;
                } finally {
                    agent.busyDec();
                }
                core.stageDone(s, output);
            }
        } catch (InterruptedException | IOException e) {
            // termina o worker
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
            core.agents.workerExited(agent);
        }
    }
}
