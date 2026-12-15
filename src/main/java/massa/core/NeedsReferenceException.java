package massa.core;

/** Lancada quando a variante so pode ser representada lendo a sequencia de referencia. */
public class NeedsReferenceException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public NeedsReferenceException(Spdi spdi) {
        super("SPDI sem base ancora exige a sequencia de referencia: " + spdi);
    }

    public NeedsReferenceException(String message) {
        super(message);
    }
}
