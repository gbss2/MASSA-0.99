package massa.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import massa.core.GenomeBuild;
import massa.core.RsId;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import massa.source.dbsnp.FixtureFetcher;
import massa.source.dbsnp.RsResolver;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Trava coordenadas e normalizacao de rsIDs conhecidos (M1-T09). */
class RsToKeyRegressionTest {

    record Row(String rsid, String build, String expectedKey, String origem) {
        @Override public String toString() { return rsid + " -> " + expectedKey + " (" + origem + ")"; }
    }

    static List<Row> rows() throws IOException {
        List<Row> out = new ArrayList<>();
        try (InputStream in = RsToKeyRegressionTest.class.getResourceAsStream("/regression/rs_to_key.tsv")) {
            String[] lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n");
            for (int i = 1; i < lines.length; i++) {
                if (lines[i].isBlank()) continue;
                String[] c = lines[i].split("\t");
                out.add(new Row(c[0], c[1], c[2], c[3]));
            }
        }
        return out;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void rsidResolveParaChaveEsperada(Row r) throws Exception {
        RsResolver resolver = new RsResolver(new FixtureFetcher(), new VariantNormalizer(null));
        assertThat(resolver.resolve(RsId.parse(r.rsid()), GenomeBuild.parse(r.build())).keys())
                .contains(VariantKey.parse(r.expectedKey()));
    }

    /** So vale com fixtures reais: enquanto houver fixture sintetica, o teste fica como ignorado. */
    @Test
    void nenhumaOrigemMemoriaComFixturesReais() throws Exception {
        boolean sintetica = false;
        for (Row r : rows()) {
            sintetica |= FixtureFetcher.read(r.rsid().substring(2)).contains("\"_massa_fixture\"");
        }
        Assumptions.assumeFalse(sintetica, "fixtures sinteticas: rode scripts/fetch-refsnp-fixtures.sh");
        assertThat(rows()).noneMatch(r -> r.origem().equals("memoria"));
    }
}
