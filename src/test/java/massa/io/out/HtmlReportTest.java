package massa.io.out;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HtmlReportTest {
    @Test
    void relatorioSeguroESemRede(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("r.html");
        Path cut = dir.resolve("r2.html");
        try (MassaStore s = OutputFixture.open(dir)) {
            String run = OutputFixture.create(s);
            HtmlReport.write(s, run, out, HtmlReport.DEFAULT_MAX_ROWS);
            HtmlReport.write(s, run, cut, 2);
        }
        String html = Files.readString(out);
        assertThat(html).doesNotContain("<script>alert").contains("\\u003cscript>alert(1)\\u003c/script>");
        assertThat(html).contains("Somente para pesquisa. Não validado para uso diagnóstico.");
        assertThat(html).doesNotContain("http://").doesNotContain("https://");
        assertThat(html).doesNotContain("innerHTML").doesNotContain("/*__ROWS__*/").doesNotContain("/*__MANIFEST__*/");
        assertThat(html).contains("\"total\":3").contains("Exibindo as primeiras");
        assertThat(Files.readString(cut)).contains("\"total\":3").contains("GRCh38:2:100:A:G").doesNotContain("GRCh38:X:5:G:GA");
    }
}
