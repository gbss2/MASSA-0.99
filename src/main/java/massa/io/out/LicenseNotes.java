package massa.io.out;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.store.RunManifest;

/** Avisos de licenca que vao no rodape do TSV e do HTML quando a fonte foi usada na execucao. */
public final class LicenseNotes {
    private static final Map<String, String> NOTES = Map.of(
            "omim", "Contem dados do OMIM (https://omim.org): uso academico individual; proibida a redistribuicao.");

    private LicenseNotes() {}

    public static List<String> of(RunManifest m) {
        List<String> out = new ArrayList<>();
        for (RunManifest.Source s : m.sources()) {
            String n = NOTES.get(s.name());
            if (n != null && !out.contains(n)) out.add(n);
        }
        return out;
    }
}
