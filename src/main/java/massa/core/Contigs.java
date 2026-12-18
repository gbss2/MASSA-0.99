package massa.core;

import java.util.Locale;

/** Normalizacao de nomes de contig e conversao de/para acessos RefSeq NC_. */
public final class Contigs {
    private Contigs() {}

    // Versao do acesso NC_0000NN.v para 1..22, X(23), Y(24).
    private static final int[] V38 = {11,12,12,12,10,12,14,11,12,11,10,12,11,9,10,10,11,10,10,11,9,11,11,10};
    private static final int[] V37 = {10,11,11,11,9,11,13,10,11,10,9,11,10,8,9,9,10,9,9,10,8,10,10,9};
    private static final String MT_ACC = "NC_012920.1";

    /** Remove o prefixo chr (qualquer caixa), converte M em MT e devolve em maiusculas. */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("contig vazio");
        String c = raw.trim();
        if (c.length() > 3 && c.substring(0, 3).equalsIgnoreCase("chr")) c = c.substring(3);
        c = c.toUpperCase(Locale.ROOT);
        if (c.equals("M")) c = "MT";
        return c;
    }

    /** Verdadeiro para 1..22, X, Y e MT. */
    public static boolean isPrimary(String c) {
        String n = normalize(c);
        if (n.equals("X") || n.equals("Y") || n.equals("MT")) return true;
        if (!n.matches("[1-9][0-9]?")) return false;
        int i = Integer.parseInt(n);
        return i >= 1 && i <= 22;
    }

    public static String fromRefSeq(String accession, GenomeBuild b) {
        if (accession == null) throw new IllegalArgumentException("acesso nulo");
        String a = accession.trim();
        if (a.equals(MT_ACC)) return "MT";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("NC_0000(\\d{2})\\.(\\d+)").matcher(a);
        if (!m.matches()) throw new IllegalArgumentException("acesso desconhecido: " + accession);
        int n = Integer.parseInt(m.group(1));
        int v = Integer.parseInt(m.group(2));
        if (n < 1 || n > 24 || versions(b)[n - 1] != v)
            throw new IllegalArgumentException("acesso " + accession + " nao pertence a " + b.label());
        return n == 23 ? "X" : n == 24 ? "Y" : Integer.toString(n);
    }

    public static String toRefSeq(String contig, GenomeBuild b) {
        String c = normalize(contig);
        if (c.equals("MT")) return MT_ACC;
        int n;
        if (c.equals("X")) n = 23;
        else if (c.equals("Y")) n = 24;
        else if (c.matches("[1-9][0-9]?") && Integer.parseInt(c) <= 22) n = Integer.parseInt(c);
        else throw new IllegalArgumentException("contig sem acesso RefSeq conhecido: " + contig);
        return String.format("NC_%06d.%d", n, versions(b)[n - 1]);
    }

    private static int[] versions(GenomeBuild b) {
        return b == GenomeBuild.GRCH38 ? V38 : V37;
    }
}
