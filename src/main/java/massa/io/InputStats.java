package massa.io;

import java.util.ArrayList;
import java.util.List;

/** Contadores de leitura de uma entrada: o que virou variante e o que ficou de fora, e por que. */
public final class InputStats {
    private static final int MAX_MESSAGES = 10;

    public long records;
    public long rows;
    public long skippedSymbolic;
    public long skippedContig;
    public long failedNormalization;
    public long refBlocks;
    public long lineErrors;
    private final List<String> messages = new ArrayList<>();

    /** Guarda as 10 primeiras mensagens de erro. */
    public void message(String m) {
        if (messages.size() < MAX_MESSAGES) messages.add(m);
    }

    public List<String> messages() { return List.copyOf(messages); }

    /** Resumo de uma linha, para o fim de 'massa annotate'. */
    public String summary() {
        return "registros lidos: " + records + "; variantes: " + rows
                + "; alelos simbolicos ignorados: " + skippedSymbolic
                + "; contigs fora dos primarios: " + skippedContig
                + "; falhas de normalizacao: " + failedNormalization
                + "; blocos de referencia: " + refBlocks
                + "; linhas com erro: " + lineErrors;
    }
}
