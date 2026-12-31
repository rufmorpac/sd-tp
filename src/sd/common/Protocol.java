package sd.common;

/**
 * Constantes do protocolo cliente <-> coordenador.
 *
 * Cada mensagem é uma frame [int tag][int tamanho][bytes]. A tag identifica o
 * pedido (gerada pelo cliente) e o servidor responde com a mesma tag.
 * Os dados de um pedido começam pelo código de operação.
 * Os dados de uma resposta começam por OK/ERR (exceto SUBMIT, que usa eventos).
 */
public final class Protocol {
    private Protocol() {}

    // Códigos de operação
    public static final int REGISTER = 1;
    public static final int LOGIN = 2;
    public static final int SUBMIT = 3;
    public static final int STATUS = 4;
    public static final int ADD_AGENT = 10;
    public static final int REMOVE_AGENT = 11;
    public static final int NEW_WINDOW = 12;
    public static final int ADMIN_STATUS = 13;

    // Estado das respostas
    public static final int OK = 0;
    public static final int ERR = 1;

    // Eventos da sequência de respostas a um SUBMIT (todos com a tag do pedido)
    public static final int EV_ACCEPTED = 0; // int taskId
    public static final int EV_BLOCKED = 1;  // int taskId
    public static final int EV_RESUMED = 2;  // int taskId
    public static final int EV_DONE = 3;     // int taskId, lista de strings
    public static final int EV_ERROR = 4;    // int taskId (-1 se rejeitada), str mensagem

    // Alvo de NEW_WINDOW
    public static final int WINDOW_CLIENT = 0;
    public static final int WINDOW_INSTITUTION = 1;
}
