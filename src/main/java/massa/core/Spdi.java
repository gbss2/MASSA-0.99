package massa.core;

/** Representacao SPDI do NCBI: posicao 0-based (interbase). */
public record Spdi(String seqId, int position0, String deleted, String inserted) {

    public Spdi {
        if (seqId == null || seqId.isBlank()) throw new IllegalArgumentException("seq_id vazio");
        if (position0 < 0) throw new IllegalArgumentException("posicao SPDI negativa: " + position0);
        if (deleted == null || inserted == null) throw new IllegalArgumentException("alelo SPDI ausente");
    }

    public static Spdi parse(String s) {
        String[] p = s.split(":", -1);
        if (p.length != 4) throw new IllegalArgumentException("SPDI invalido: " + s);
        return new Spdi(p[0], Integer.parseInt(p[1]), p[2], p[3]);
    }

    @Override
    public String toString() {
        return seqId + ":" + position0 + ":" + deleted + ":" + inserted;
    }

    /** Converte para chave 1-based. Insercao/delecao pura precisa de base ancora (VariantNormalizer.fromSpdi). */
    public VariantKey toVariantKey(GenomeBuild b) {
        if (deleted.isEmpty() || inserted.isEmpty()) throw new NeedsReferenceException(this);
        return new VariantKey(b, Contigs.fromRefSeq(seqId, b), position0 + 1, deleted, inserted);
    }
}
