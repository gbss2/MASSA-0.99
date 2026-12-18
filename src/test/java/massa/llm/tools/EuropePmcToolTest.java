package massa.llm.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import massa.llm.CitationVerifier;
import org.junit.jupiter.api.Test;

/** search.real.json e esummary-*.real.json sao respostas reais (18/12/2026), reduzidas aos campos lidos. */
class EuropePmcToolTest {
    static String res(String n) throws IOException {
        try (InputStream in = EuropePmcToolTest.class.getResourceAsStream("/fixtures/europepmc/" + n)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void respostaRealComGeneProtein() throws Exception {
        List<URI> calls = new ArrayList<>();
        String real = res("search.real.json");
        EuropePmcTool tool = new EuropePmcTool(uri -> {
            calls.add(uri);
            return real;
        });
        List<EuropePmcTool.Article> a = tool.search("APOE", "ENSP00000252486.3:p.Cys130Arg", 3);
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).getRawQuery()).startsWith("query=GENE_PROTEIN%3AAPOE%20AND%20%22p.Cys130Arg%22");
        assertThat(a).hasSize(3);
        assertThat(a.get(0).pmid()).isEqualTo("42771289");
        assertThat(a.get(0).year()).isEqualTo("2026");
        assertThat(a.get(0).journal()).isEqualTo("Molecular biology reports");
        assertThat(a.get(0).abstractText()).isNotBlank();
    }

    @Test
    void semResultadoRepeteComConsultaLivre() throws Exception {
        List<String> queries = new ArrayList<>();
        String real = res("search.real.json");
        EuropePmcTool tool = new EuropePmcTool(uri -> {
            queries.add(uri.getRawQuery());
            return uri.getRawQuery().contains("GENE_PROTEIN") ? "{\"hitCount\":0,\"resultList\":{\"result\":[]}}" : real;
        });
        assertThat(tool.search("APOE", "p.Cys130Arg", 3)).hasSize(3);
        assertThat(queries).hasSize(2);
        assertThat(queries.get(1)).startsWith("query=APOE%20AND%20%22Cys130Arg%22");
    }

    @Test
    void esummaryReal() throws Exception {
        CitationVerifier v = new CitationVerifier(uri -> res("esummary-"
                + uri.toString().substring(uri.toString().lastIndexOf('=') + 1) + ".real.json"));
        assertThat(v.exists("42771289")).isTrue();
        assertThat(v.exists("99999999")).isFalse();
    }
}
