package sd.server;

/** Erro de negócio com mensagem para enviar ao cliente. */
public class CoordException extends Exception {
    private static final long serialVersionUID = 1L;

    public CoordException(String msg) {
        super(msg);
    }
}
