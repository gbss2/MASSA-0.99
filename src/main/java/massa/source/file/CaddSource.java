package massa.source.file;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.source.AccessMode;
import massa.source.SourceInfo;

/**
 * CADD v1.7 (whole_genome_SNVs.tsv.gz + .tbi, baixados pelo usuario): colunas Chrom, Pos, Ref,
 * Alt, RawScore, PHRED. Livre so para uso nao comercial; fica fora da lista padrao de fontes.
 */
public final class CaddSource extends TabixTsvSource {
    public static final String FILE = "whole_genome_SNVs.tsv.gz";
    static final List<String> FIELDS = List.of("cadd.phred", "cadd.raw");
    private final SourceInfo info;

    public CaddSource(Path gz, GenomeBuild build) throws IOException {
        super(RevelSource.requireIndex(gz, "tabix -s1 -b2 -e2 -c '#'"), build, 0, 1, 2, 3, true);
        this.info = new SourceInfo("cadd", "v1.7", null, AccessMode.FILE, "CADD: nao comercial",
                "https://cadd.gs.washington.edu/download");
    }

    @Override public SourceInfo info() { return info; }

    @Override public List<String> fields() { return FIELDS; }

    @Override
    protected Map<String, AnnotationValue> extract(List<String[]> rows) {
        String[] r = rows.get(0);
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        m.put("cadd.phred", cell(r[5]));
        m.put("cadd.raw", cell(r[4]));
        return m;
    }
}
