package massa;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import massa.cli.Main;
import massa.data.DataCatalog;
import massa.source.SourceRegistry;
import org.junit.jupiter.api.Test;

/** M8-T02: toda base e toda fonte tem linha em DATA_LICENSES.md; o aviso de pesquisa aparece nas tres interfaces. */
class LicenseNoticeTest {

    private static Set<String> licenseRows() throws Exception {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = Pattern.compile("(?m)^\\| ([a-z0-9_-]+) \\|").matcher(Files.readString(Path.of("DATA_LICENSES.md")));
        while (m.find()) names.add(m.group(1));
        return names;
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private static void assertNotice(String text) {
        assertThat(plain(text)).contains("somente para pesquisa").contains("nao validado para uso diagnostico");
    }

    @Test
    void cadaBaseDoCatalogoTemLinha() throws Exception {
        Set<String> rows = licenseRows();
        for (DataCatalog.Entry e : DataCatalog.defaults().entries()) assertThat(rows).as("base %s", e.name()).contains(e.name());
    }

    @Test
    void cadaFonteDoRegistroTemLinha() throws Exception {
        assertThat(licenseRows()).containsAll(SourceRegistry.defaults().names());
    }

    @Test
    void avisoNoRelatorioENaInterfaceWeb() throws Exception {
        for (String r : new String[] {"/massa/report/template.html", "/massa/web/index.html"}) {
            try (InputStream in = LicenseNoticeTest.class.getResourceAsStream(r)) {
                assertThat(in).as(r).isNotNull();
                assertNotice(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void avisoNaSaidaDoCli() {
        PrintStream old = System.err;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setErr(new PrintStream(buf, true, StandardCharsets.UTF_8));
        try {
            Main.commandLine().execute("runs", "--help");
        } finally {
            System.setErr(old);
        }
        assertNotice(buf.toString(StandardCharsets.UTF_8));
    }
}
