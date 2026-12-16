package massa.data;

import java.util.List;
import java.util.Optional;
import massa.core.GenomeBuild;

/** Bases que o MASSA sabe baixar. O primeiro URL de cada entrada e o arquivo principal. */
public final class DataCatalog {
    public record Entry(String name, GenomeBuild build, List<String> urls, String checksumUrlOrNull, String license) {
        public Entry {
            urls = List.copyOf(urls);
            if (urls.isEmpty()) throw new IllegalArgumentException("entrada sem URL: " + name);
        }
    }

    private final List<Entry> entries;

    public DataCatalog(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    public static DataCatalog defaults() {
        String base = "https://ftp.ncbi.nlm.nih.gov/pub/clinvar/";
        return new DataCatalog(List.of(
                clinvar(base + "vcf_GRCh38/", GenomeBuild.GRCH38),
                clinvar(base + "vcf_GRCh37/", GenomeBuild.GRCH37)));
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
