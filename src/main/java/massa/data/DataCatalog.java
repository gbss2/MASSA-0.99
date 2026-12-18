package massa.data;

import java.util.List;
import java.util.Optional;
import massa.core.GenomeBuild;

/** Bases que o MASSA sabe baixar. O primeiro URL de cada entrada e o arquivo principal. */
public final class DataCatalog {
    /**
     * helpOrNull: instrucoes para bases que o usuario baixa a mao (licenca ou tamanho); nesse caso
     * urls fica vazia e 'massa data download' so imprime a ajuda.
     */
    public record Entry(String name, GenomeBuild build, List<String> urls, String checksumUrlOrNull, String license,
                        String helpOrNull) {
        public Entry {
            urls = List.copyOf(urls);
            if (urls.isEmpty() && helpOrNull == null) throw new IllegalArgumentException("entrada sem URL: " + name);
        }

        public Entry(String name, GenomeBuild build, List<String> urls, String checksumUrlOrNull, String license) {
            this(name, build, urls, checksumUrlOrNull, license, null);
        }

        public boolean manual() { return urls.isEmpty(); }

        /** Entrada sem URL: o usuario baixa e copia para o diretorio indicado na ajuda. */
        public static Entry manual(String name, GenomeBuild build, String license, String help) {
            return new Entry(name, build, List.of(), null, license, help);
        }
    }

    private final List<Entry> entries;

    public DataCatalog(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    public static DataCatalog defaults() {
        String base = "https://ftp.ncbi.nlm.nih.gov/pub/clinvar/";
        List<Entry> all = new java.util.ArrayList<>();
        all.add(clinvar(base + "vcf_GRCh38/", GenomeBuild.GRCH38));
        all.add(clinvar(base + "vcf_GRCh37/", GenomeBuild.GRCH37));
        for (GenomeBuild b : GenomeBuild.values()) {
            all.add(Entry.manual("gnomad", b, "gnomAD terms of use",
                    "Baixe os VCFs de sitios do gnomAD v4.1 (exomas ou genomas), um por cromossomo, de "
                            + "https://gnomad.broadinstitute.org/downloads para <dir>/gnomad/" + b.label()
                            + "/. Tamanho: centenas de GB."));
        }
        all.add(new Entry("alphamissense", GenomeBuild.GRCH38,
                List.of("https://zenodo.org/records/10813168/files/AlphaMissense_hg38.tsv.gz"), null, "CC BY 4.0"));
        return new DataCatalog(all);
    }

    /** Bases TSV que precisam de indice tabix depois do download (colunas 1-based). */
    private static final java.util.Map<String, TabixIndexer.Spec> TABIX = java.util.Map.of(
            "alphamissense", new TabixIndexer.Spec(1, 2, '#', 0));

    public static Optional<TabixIndexer.Spec> tabix(String name) {
        return Optional.ofNullable(TABIX.get(name));
    }

    private static Entry clinvar(String dir, GenomeBuild b) {
        return new Entry("clinvar", b, List.of(dir + "clinvar.vcf.gz", dir + "clinvar.vcf.gz.tbi"),
                dir + "clinvar.vcf.gz.md5", "Public domain (NCBI)");
    }

    public List<Entry> entries() { return entries; }

    public Optional<Entry> find(String name, GenomeBuild b) {
        return entries.stream().filter(e -> e.name().equals(name) && e.build() == b).findFirst();
    }
}
