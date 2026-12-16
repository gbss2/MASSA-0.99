package massa.bench;

import htsjdk.samtools.SAMSequenceDictionary;
import htsjdk.samtools.SAMSequenceRecord;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.VariantContextBuilder;
import htsjdk.variant.variantcontext.writer.Options;
import htsjdk.variant.variantcontext.writer.VariantContextWriter;
import htsjdk.variant.variantcontext.writer.VariantContextWriterBuilder;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import htsjdk.variant.vcf.VCFHeaderLineCount;
import htsjdk.variant.vcf.VCFHeaderLineType;
import htsjdk.variant.vcf.VCFInfoHeaderLine;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Escreve um VCF com a forma do ClinVar (bgzip + indice tabix), so de SNVs, para testes e para
 * medir o benchmark sem rede. Nao e o ClinVar real: as posicoes e os valores sao inventados.
 * Uso: java -cp ... massa.bench.FakeClinvar saida.vcf.gz registros semente
 */
public final class FakeClinvar {
    // Comprimentos do GRCh38, 1..22, X, Y.
    static final int[] LEN = {248956422, 242193529, 198295559, 190214555, 181538259, 170805979, 159345973,
            145138636, 138394717, 133797422, 135086622, 133275309, 114364328, 107043718, 101991189, 90338345,
            83257441, 80373285, 58617616, 64444167, 46709983, 50818468, 156040895, 57227415};
    private static final String[] SIG = {"Pathogenic", "Likely_pathogenic", "Uncertain_significance", "Likely_benign", "Benign"};
    private static final char[] B = {'A', 'C', 'G', 'T'};

    private FakeClinvar() {}

    static String name(int i) { return i < 22 ? String.valueOf(i + 1) : (i == 22 ? "X" : "Y"); }

    /** Escreve `records` SNVs espalhados pelos contigs em proporcao ao comprimento. */
    public static void write(Path out, int records, long seed) {
        Random r = new Random(seed);
        List<SAMSequenceRecord> seqs = new ArrayList<>();
        long total = 0;
        for (int i = 0; i < LEN.length; i++) {
            seqs.add(new SAMSequenceRecord(name(i), LEN[i]));
            total += LEN[i];
        }
        SAMSequenceDictionary dict = new SAMSequenceDictionary(seqs);
        VCFHeader h = new VCFHeader();
        h.addMetaDataLine(new VCFHeaderLine("fileDate", "20261102"));
        for (String k : List.of("CLNSIG", "CLNREVSTAT", "CLNDN", "GENEINFO")) {
            h.addMetaDataLine(new VCFInfoHeaderLine(k, VCFHeaderLineCount.UNBOUNDED, VCFHeaderLineType.String, k));
        }
        h.addMetaDataLine(new VCFInfoHeaderLine("ALLELEID", 1, VCFHeaderLineType.Integer, "ALLELEID"));
        h.setSequenceDictionary(dict);
        int id = 0;
        try (VariantContextWriter w = new VariantContextWriterBuilder()
                .setOutputPath(out).setReferenceDictionary(dict).setOption(Options.INDEX_ON_THE_FLY).build()) {
            w.writeHeader(h);
            for (int c = 0; c < LEN.length; c++) {
                int count = (int) Math.round((double) records * LEN[c] / total);
                double step = (double) LEN[c] / (count + 1);
                for (int j = 1; j <= count; j++) {
                    int pos = (int) (j * step);
                    int ri = r.nextInt(4);
                    char ref = B[ri];
                    char alt = B[(ri + 1 + r.nextInt(3)) % 4];
                    id++;
                    w.add(new VariantContextBuilder("f", name(c), pos, pos,
                            List.of(Allele.create(String.valueOf(ref), true), Allele.create(String.valueOf(alt))))
                            .id(String.valueOf(id))
                            .attribute("CLNSIG", SIG[r.nextInt(SIG.length)])
                            .attribute("CLNREVSTAT", "criteria_provided,_single_submitter")
                            .attribute("CLNDN", "Doenca_" + id).attribute("ALLELEID", id)
                            .attribute("GENEINFO", "GENE" + (id % 20000) + ":" + id)
                            .make());
                }
            }
        }
    }

    public static void main(String[] args) {
        write(Path.of(args[0]), Integer.parseInt(args[1]), Long.parseLong(args[2]));
    }
}
