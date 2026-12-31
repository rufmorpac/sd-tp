package sd.client;

/** Erro devolvido pelo coordenador (pedido recusado). */
public class ServiceException extends Exception {
    private static final long serialVersionUID = 1L;

    public ServiceException(String msg) {
        super(msg);
    }
}
