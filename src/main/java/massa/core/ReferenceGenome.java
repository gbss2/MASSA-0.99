package massa.core;

/** Acesso a sequencia de referencia, coordenadas 1-based fechadas. */
public interface ReferenceGenome {
    char base(String contig, int pos1);

    String bases(String contig, int start1, int end1);
}
