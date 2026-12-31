package sd.client;

/** Notificações sobre uma tarefa submetida (todas opcionais). */
public interface TaskObserver {
    default void accepted(int taskId) { }
    default void blocked(int taskId) { }
    default void resumed(int taskId) { }
}
