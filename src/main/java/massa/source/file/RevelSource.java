package massa.source.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.source.AccessMode;
import massa.source.SourceInfo;

/**
 * REVEL (Ioannidis et al. 2016), preparado pelo usuario como TSV bgzip + tabix com as colunas
 * chrom, pos, ref, alt, revel (ver a ajuda de 'massa data download revel'). So SNVs.
 */
public final class RevelSource extends TabixTsvSource {
    static final List<String> FIELDS = List.of("revel.score");
    private final SourceInfo info;

    public RevelSource(Path gz, GenomeBuild build) throws IOException {
        super(requireIndex(gz, "tabix -s1 -b2 -e2 -S1"), build, 0, 1, 2, 3, true);
        LocalDate date = LocalDate.ofInstant(Files.getLastModifiedTime(gz).toInstant(), ZoneOffset.UTC);
        this.info = new SourceInfo("revel", gz.getFileName() + " " + date, date, AccessMode.FILE,
                "REVEL: uso nao comercial (conferir)", "https://sites.google.com/site/revelgenomics/downloads");
    }

    /** O arquivo vem de fora do MASSA: sem .tbi, a mensagem diz como criar. */
    static Path requireIndex(Path gz, String tabixCommand) throws IOException {
        if (!Files.isRegularFile(gz)) throw new IOException("arquivo nao encontrado: " + gz);
        Path tbi = gz.resolveSibling(gz.getFileName() + ".tbi");
        if (!Files.isRegularFile(tbi)) {
            throw new IOException("falta o indice " + tbi.getFileName() + ". Crie com: " + tabixCommand + " " + gz.getFileName());
        }
        return gz;
    }

    @Override public SourceInfo info() { return info; }

    @Override public List<String> fields() { return FIELDS; }

    @Override
    protected Map<String, AnnotationValue> extract(List<String[]> rows) {
        return Map.of("revel.score", cell(maxBy(rows, 4)[4]));
    }
}
