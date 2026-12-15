package massa.core;

import htsjdk.samtools.reference.IndexedFastaSequenceFile;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Locale;

/** FASTA indexada (.fai) lida com htsjdk; aceita contigs com ou sem prefixo chr e MT/chrM. */
public final class FastaReference implements ReferenceGenome, AutoCloseable {
    private final IndexedFastaSequenceFile fasta;

    public FastaReference(Path fastaPath) {
        try {
            this.fasta = new IndexedFastaSequenceFile(fastaPath);
        } catch (IOException e) {
            throw new UncheckedIOException("nao foi possivel abrir a FASTA " + fastaPath.getFileName(), e);
        }
    }

    @Override
    public char base(String contig, int pos1) {
        return bases(contig, pos1, pos1).charAt(0);
    }

    @Override
    public String bases(String contig, int start1, int end1) {
        if (start1 < 1 || end1 < start1) throw new IllegalArgumentException("intervalo invalido: " + start1 + "-" + end1);
        String name = resolve(contig);
        return new String(fasta.getSubsequenceAt(name, start1, end1).getBases(), java.nio.charset.StandardCharsets.US_ASCII)
                .toUpperCase(Locale.ROOT);
    }

    private String resolve(String contig) {
        String c = Contigs.normalize(contig);
        String[] candidates = c.equals("MT")
                ? new String[] {"MT", "chrM", "chrMT", "M"}
                : new String[] {c, "chr" + c};
        for (String cand : candidates) {
            if (fasta.getIndex().hasIndexEntry(cand)) return cand;
        }
        throw new IllegalArgumentException("contig ausente na FASTA: " + contig);
    }

    @Override
    public void close() {
        try {
            fasta.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
