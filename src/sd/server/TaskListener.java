package sd.server;

import java.util.List;

/**
 * Como o núcleo avisa a parte de rede sobre o progresso de uma tarefa.
 *
 * Contrato: as implementações NÃO podem bloquear nem escrever em sockets;
 * apenas põem a mensagem na fila de saída da conexão (Outbox). Isto permite
 * chamá-las com locks do núcleo presos (o lock da Outbox é uma "folha":
 * nunca adquire outros locks).
 */
public interface TaskListener {
    void onAccepted(int taskId);
    void onBlocked(int taskId);
    void onResumed(int taskId);
    void onDone(int taskId, List<String> output);
    void onError(int taskId, String msg);
}
