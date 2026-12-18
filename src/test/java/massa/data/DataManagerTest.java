package massa.data;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import massa.core.GenomeBuild;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataManagerTest {
    @TempDir Path dir;
    private WireMockServer wm;
    private final byte[] body = "conteudo de teste do clinvar".getBytes(StandardCharsets.UTF_8);

    @BeforeEach void start() {
        wm = new WireMockServer(wireMockConfig().dynamicPort().bindAddress("127.0.0.1"));
        wm.start();
        wm.stubFor(get("/clinvar.vcf.gz").willReturn(aResponse().withBody(body)));
        wm.stubFor(get("/clinvar.vcf.gz.tbi").willReturn(aResponse().withBody("indice")));
    }

    @AfterEach void stop() { wm.stop(); }

    private DataManager manager() {
        String base = "http://127.0.0.1:" + wm.port() + "/";
        DataCatalog cat = new DataCatalog(List.of(new DataCatalog.Entry("clinvar", GenomeBuild.GRCH38,
                List.of(base + "clinvar.vcf.gz", base + "clinvar.vcf.gz.tbi"), base + "clinvar.vcf.gz.md5", "PD")));
        return new DataManager(dir, cat);
    }

    @Test void baixaConfereEGravaManifesto() throws Exception {
        String md5 = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(body));
        wm.stubFor(get("/clinvar.vcf.gz.md5").willReturn(aResponse().withBody(md5 + "  clinvar.vcf.gz\n")));
        DataManager m = manager();
        assertThatThrownBy(() -> m.resolve("clinvar", GenomeBuild.GRCH38))
                .isInstanceOf(massa.source.SourceRegistry.NotInstalledException.class).hasMessageContaining("massa data download clinvar");
        Path main = m.download("clinvar", GenomeBuild.GRCH38);
        assertThat(main).hasBinaryContent(body);
        assertThat(main.resolveSibling("clinvar.vcf.gz.tbi")).exists();
        assertThat(m.resolve("clinvar", GenomeBuild.GRCH38)).isEqualTo(main);
        assertThat(m.list()).hasSize(1);
        assertThat(m.list().get(0).path("files")).hasSize(2);
        assertThat(m.list().get(0).path("sha256").asText()).hasSize(64);
    }

    @Test void md5ErradoNaoDeixaArquivo() {
        wm.stubFor(get("/clinvar.vcf.gz.md5").willReturn(aResponse().withBody("0".repeat(32) + "  clinvar.vcf.gz\n")));
        DataManager m = manager();
        assertThatThrownBy(() -> m.download("clinvar", GenomeBuild.GRCH38)).isInstanceOf(IOException.class)
                .hasMessageContaining("MD5");
        Path d = dir.resolve("clinvar").resolve("GRCh38");
        assertThat(d.resolve("clinvar.vcf.gz")).doesNotExist();
        assertThat(d.resolve("clinvar.vcf.gz.part")).doesNotExist();
        assertThat(dir.resolve("manifest.json")).doesNotExist();
    }

    @Test void recusaHttpForaDoLocalhost() {
        DataManager m = new DataManager(dir, new DataCatalog(List.of(new DataCatalog.Entry("x", GenomeBuild.GRCH38,
                List.of("http://example.org/x.gz"), null, "t"))));
        assertThatThrownBy(() -> m.download("x", GenomeBuild.GRCH38)).isInstanceOf(IllegalArgumentException.class);
    }
}
