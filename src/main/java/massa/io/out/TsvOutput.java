package massa.io.out;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import massa.core.AnnotationValue;
import massa.store.MassaStore;
import massa.store.RunManifest;

/** TSV para planilhas: manifesto e legenda em comentarios, uma coluna por fonte.campo. */
public final class TsvOutput {
    static final String LEGEND = "# legenda: . = ausente na base; NQ = nao consultado; ERR = falha da fonte";

    private TsvOutput() {}

    public static void write(MassaStore store, String runId, Path out) throws Exception {
        RunManifest m = RunManifest.load(store, runId);
        List<String[]> fields = StoredVariants.fields(store, runId);
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            for (String l : m.toHeaderLines("#")) line(w, l);
            line(w, LEGEND);
            List<String> head = new ArrayList<>(List.of("vkey", "chrom", "pos", "ref", "alt", "input_id", "filter", "qual", "genotype"));
            for (String[] f : fields) head.add(f[1].startsWith(f[0] + ".") ? f[1] : f[0] + "." + f[1]);
            line(w, String.join("\t", head));
            StoredVariants.forEach(store, runId, -1, v -> {
                List<String> row = new ArrayList<>(head.size());
                row.add(v.vkey());
                row.add(v.chrom());
                row.add(String.valueOf(v.pos()));
                row.add(v.ref());
                row.add(v.alt());
                row.add(cell(v.inputId()));
                row.add(cell(v.filter()));
                row.add(v.qual() == null ? "." : String.valueOf(v.qual()));
                row.add(cell(v.genotype()));
                for (String[] f : fields) {
                    AnnotationValue a = StoredVariants.value(v, f[0], f[1]);
                    row.add(a == null ? "NQ" : cell(a.render()));
                }
                line(w, String.join("\t", row));
            });
            for (String n : LicenseNotes.of(m)) line(w, "# nota: " + n);
        }
    }

    /** Valor de celula: '.' quando falta; tabulacao e quebra de linha viram espaco. */
    static String cell(String s) {
        if (s == null || s.isEmpty()) return ".";
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static void line(BufferedWriter w, String s) throws java.io.IOException {
        w.write(s);
        w.write('\n');
    }
}
