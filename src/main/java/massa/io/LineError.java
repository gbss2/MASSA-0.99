package massa.io;

/** Linha rejeitada de um arquivo de entrada (numeracao a partir de 1). */
public record LineError(int lineNumber, String text, String message) {}
