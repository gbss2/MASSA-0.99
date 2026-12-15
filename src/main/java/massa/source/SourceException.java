package massa.source;

/** Falha da fonte (rede, arquivo, formato), nunca "variante nao encontrada". */
public class SourceException extends Exception {
    private static final long serialVersionUID = 1L;

    public SourceException(String message) { super(message); }

    public SourceException(String message, Throwable cause) { super(message, cause); }
}
