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
        for (GenomeBuild b : GenomeBuild.values()) {
            String f = "revel_" + b.label().toLowerCase(java.util.Locale.ROOT) + ".tsv.gz";
            all.add(Entry.manual("revel", b, "REVEL: uso nao comercial (conferir)",
                    "Baixe o REVEL de https://sites.google.com/site/revelgenomics/downloads (licenca: uso nao comercial; "
                            + "confira os termos). Converta para TSV com as colunas chrom, pos, ref, alt, revel na "
                            + "coordenada do " + b.label() + ", ordene, comprima com bgzip e indexe com "
                            + "'tabix -s1 -b2 -e2 -S1'. Copie " + f + " e " + f + ".tbi para <dir>/revel/" + b.label() + "/."));
        }
        for (GenomeBuild b : GenomeBuild.values()) {
            all.add(Entry.manual("cadd", b, "CADD: nao comercial",
                    "Baixe whole_genome_SNVs.tsv.gz e whole_genome_SNVs.tsv.gz.tbi (CADD v1.7, " + b.label()
                            + ") de https://cadd.gs.washington.edu/download para <dir>/cadd/" + b.label()
                            + "/. Livre apenas para uso nao comercial. 81 GB."));
        }
        for (GenomeBuild b : GenomeBuild.values()) { // a tabela de genes nao depende do build
            all.add(new Entry("hgnc", b, List.of(
                    "https://storage.googleapis.com/public-download-files/hgnc/json/json/hgnc_complete_set.json"),
                    null, "CC0 (HGNC)"));
        }
        for (GenomeBuild b : GenomeBuild.values()) { // ontologia e anotacoes por gene: nao dependem do build
            all.add(new Entry("hpo", b, List.of("https://purl.obolibrary.org/obo/hp.obo",
                    "https://github.com/obophenotype/human-phenotype-ontology/releases/latest/download/genes_to_phenotype.txt"),
                    null, "HPO: uso livre com atribuicao (https://hpo.jax.org/license; conferir)"));
        }
        for (GenomeBuild b : GenomeBuild.values()) { // conjuntos de genes: nao dependem do build
            all.add(new Entry("reactome", b, List.of("https://reactome.org/download/current/ReactomePathways.gmt.zip"),
                    null, "Reactome CC BY 4.0 (conferir)"));
            all.add(Entry.manual("go", b, "GO CC BY 4.0 (conferir)",
                    "Baixe um GMT do Gene Ontology por gene (BP, MF ou CC) com simbolos HGNC, gerado a partir das anotacoes "
                            + "mensais de https://geneontology.org/docs/download-go-annotations/, e salve em <dir>/go/. O arquivo da "
                            + "Reactome vem compactado (.zip): extraia o .gmt antes de usar em 'massa enrich'."));
        }
        for (GenomeBuild b : GenomeBuild.values()) { // associacoes por rsID: nao depende do build
            // Conferido em 18/12/2026: este endereco devolve 404. O endereco atual do catalogo
            // (/gwas/api/search/downloads/associations/v1.0.2) redireciona para um .zip em ftp.ebi.ac.uk,
            // host que nao pude acessar; formato e colunas do novo arquivo ainda nao conferidos.
            all.add(new Entry("gwas", b, List.of("https://www.ebi.ac.uk/gwas/api/search/downloads/alternative"),
                    null, "EBI terms of use (https://www.ebi.ac.uk/gwas/docs/file-downloads)"));
        }
        for (GenomeBuild b : GenomeBuild.values()) {
            all.add(Entry.manual("omim", b, "OMIM: uso academico individual; proibida redistribuicao",
                    "Cadastre-se em https://omim.org/downloads, baixe genemap2.txt com seu token pessoal e copie para "
                            + "<dir>/omim/genemap2.txt. O MASSA nao baixa nem redistribui dados do OMIM."));
        }
        for (GenomeBuild b : GenomeBuild.values()) {
            all.add(Entry.manual("clingen", b, "ClinGen CC0 (conferir)",
                    "Baixe os CSVs de validade gene-doenca e de sensibilidade a dosagem em "
                            + "https://search.clinicalgenome.org/kb/gene-validity/download e https://search.clinicalgenome.org/kb/gene-dosage/download "
                            + "(links da pagina https://search.clinicalgenome.org/kb/downloads) e salve como <dir>/clingen/gene_validity.csv "
                            + "e <dir>/clingen/dosage.csv."));
        }
        all.add(new Entry("alphamissense", GenomeBuild.GRCH38,
                List.of("https://zenodo.org/records/10813168/files/AlphaMissense_hg38.tsv.gz"), null, "CC BY 4.0"));
        return new DataCatalog(all);
    }

    /** Bases TSV que precisam de indice tabix depois do download (colunas 1-based). */
    private static final java.util.Map<String, TabixIndexer.Spec> TABIX = java.util.Map.of(
            "alphamissense", new TabixIndexer.Spec(1, 2, '#', 0));

    /** Bases cuja licenca o usuario precisa aceitar explicitamente com --accept-license. */
    private static final java.util.Map<String, String> LICENSE_GATES = java.util.Map.of("cadd", "cadd-noncommercial");

    public static Optional<String> licenseGate(String name) {
        return Optional.ofNullable(LICENSE_GATES.get(name));
    }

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
