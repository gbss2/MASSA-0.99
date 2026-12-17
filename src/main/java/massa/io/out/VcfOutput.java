package massa.io.out;

import htsjdk.samtools.SAMSequenceDictionary;
import htsjdk.samtools.SAMSequenceRecord;
import htsjdk.variant.variantcontext.Allele;
import htsjdk.variant.variantcontext.VariantContextBuilder;
import htsjdk.variant.variantcontext.writer.Options;
import htsjdk.variant.variantcontext.writer.VariantContextWriter;
import htsjdk.variant.variantcontext.writer.VariantContextWriterBuilder;
import htsjdk.variant.vcf.VCFHeader;
import htsjdk.variant.vcf.VCFHeaderLine;
import htsjdk.variant.vcf.VCFHeaderLineType;
import htsjdk.variant.vcf.VCFHeaderVersion;
import htsjdk.variant.vcf.VCFInfoHeaderLine;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.BuildContigs;
import massa.core.GenomeBuild;
import massa.store.MassaStore;
import massa.store.RunManifest;

/**
 * VCF 4.2 so de sitios (sem amostras), uma linha por variante normalizada, ordenado, em BGZF com
 * indice tabix. Cada fonte.campo vira um INFO MASSA_<FONTE>_<CAMPO>.
 */
public final class VcfOutput {
    private VcfOutput() {}

    /** fonte "clinvar" e campo "clinvar.clnsig" -> MASSA_CLINVAR_CLNSIG. */
    static String infoId(String source, String field) {
        String f = field.startsWith(source + ".") ? field.substring(source.length() + 1) : field;
        return ("MASSA_" + source + "_" + f).toUpperCase(Locale.ROOT).replace('.', '_').replaceAll("[^A-Z0-9_]", "_");
    }

    /** Escreve out (deve terminar em .vcf.gz); o indice .tbi e criado ao lado. */
    public static void write(MassaStore store, String runId, Path out) throws Exception {
        if (!out.getFileName().toString().endsWith(".vcf.gz")) throw new IllegalArgumentException("a saida VCF deve terminar em .vcf.gz");
        RunManifest m = RunManifest.load(store, runId);
        GenomeBuild build = GenomeBuild.parse(m.genomeBuild());
        List<SAMSequenceRecord> seqs = new ArrayList<>();
        BuildContigs.of(build).forEach((n, len) -> seqs.add(new SAMSequenceRecord(n, len)));
        SAMSequenceDictionary dict = new SAMSequenceDictionary(seqs);

        Map<String, String> versions = new HashMap<>();
        for (RunManifest.Source s : m.sources()) versions.put(s.name(), s.version());
        VCFHeader h = new VCFHeader();
        h.setVCFHeaderVersion(VCFHeaderVersion.VCF4_2);
        for (String line : m.toHeaderLines("")) {
            int eq = line.indexOf('=');
            h.addMetaDataLine(new VCFHeaderLine(line.substring(0, eq), line.substring(eq + 1)));
        }
        h.addMetaDataLine(new VCFHeaderLine("reference", build.label()));
        h.addMetaDataLine(new VCFInfoHeaderLine("MASSA_KEY", 1, VCFHeaderLineType.String, "Chave canonica da variante no MASSA"));
        h.addMetaDataLine(new VCFInfoHeaderLine("MASSA_ID", 1, VCFHeaderLineType.String, "ID da variante na entrada"));
        h.addMetaDataLine(new VCFInfoHeaderLine("MASSA_GT", 1, VCFHeaderLineType.String, "Genotipo da entrada em relacao a este ALT"));
        h.addMetaDataLine(new VCFInfoHeaderLine("MASSA_FILTER_IN", 1, VCFHeaderLineType.String, "FILTER da entrada"));
        List<String[]> fields = StoredVariants.fields(store, runId);
        Map<String, String> ids = new HashMap<>();
        for (String[] f : fields) {
            String id = infoId(f[0], f[1]);
            ids.put(f[0] + "\t" + f[1], id);
            h.addMetaDataLine(new VCFInfoHeaderLine(id, 1, VCFHeaderLineType.String,
                    f[1] + " (NQ = nao consultado; ERR = falha da fonte); source=" + f[0] + " "
                            + versions.getOrDefault(f[0], ".")));
        }
        h.setSequenceDictionary(dict);

        try (VariantContextWriter w = new VariantContextWriterBuilder()
                .setOutputPath(out).setReferenceDictionary(dict)
                .setOption(Options.INDEX_ON_THE_FLY).unsetOption(Options.DO_NOT_WRITE_GENOTYPES).build()) {
            w.writeHeader(h);
            StoredVariants.forEach(store, runId, -1, v -> {
                VariantContextBuilder b = new VariantContextBuilder("massa", v.chrom(), v.pos(),
                        v.pos() + v.ref().length() - 1, List.of(Allele.create(v.ref(), true), Allele.create(v.alt())));
                b.attribute("MASSA_KEY", InfoEncoding.encode(v.vkey()));
                if (v.inputId() != null) b.attribute("MASSA_ID", InfoEncoding.encode(v.inputId()));
                if (v.genotype() != null) b.attribute("MASSA_GT", InfoEncoding.encode(v.genotype()));
                if (v.filter() != null) b.attribute("MASSA_FILTER_IN", InfoEncoding.encode(v.filter()));
                if (v.qual() != null) b.log10PError(v.qual() / -10.0);
                for (String[] f : fields) {
                    AnnotationValue a = StoredVariants.value(v, f[0], f[1]);
                    if (a == null) continue;
                    switch (a.status()) {
                        case PRESENT -> b.attribute(ids.get(f[0] + "\t" + f[1]), InfoEncoding.encode(a.value()));
                        case NOT_QUERIED -> b.attribute(ids.get(f[0] + "\t" + f[1]), "NQ");
                        case ERROR -> b.attribute(ids.get(f[0] + "\t" + f[1]), "ERR");
                        case ABSENT -> { }
                    }
                }
                w.add(b.make());
            });
        }
    }
}
