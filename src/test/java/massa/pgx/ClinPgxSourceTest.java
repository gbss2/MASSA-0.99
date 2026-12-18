package massa.pgx;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.VariantKey;
import massa.source.HttpFetcher;
import org.junit.jupiter.api.Test;

/** cyp2c19.json e a resposta real do ClinPGx (18/12/2026), reduzida pelo scripts/fetch-clinpgx-fixtures.sh. */
class ClinPgxSourceTest {
    static String fixture(String name) throws IOException {
        try (InputStream in = ClinPgxSourceTest.class.getResourceAsStream("/fixtures/clinpgx/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void geneComAnotacoesUmaConsultaPorGene() throws Exception {
        List<URI> calls = new ArrayList<>();
        String real = fixture("cyp2c19.json");
        String empty = fixture("empty.json");
        HttpFetcher http = uri -> {
            calls.add(uri);
            if (uri.getQuery().contains("CYP2C19")) return real;
            if (uri.getQuery().contains("SUMIDO")) throw new IOException("HTTP 404 " + uri);
            return empty;
        };
        ClinPgxSource s = new ClinPgxSource(http, LocalDate.of(2026, 12, 18));
        VariantKey a = VariantKey.parse("GRCh38:10:94781859:G:A");
        VariantKey b = VariantKey.parse("GRCh38:10:94842866:A:G");
        VariantKey c = VariantKey.parse("GRCh38:1:10:A:G");
        VariantKey d = VariantKey.parse("GRCh38:1:20:A:G");
        VariantKey nq = VariantKey.parse("GRCh38:1:30:A:G");
        Map<VariantKey, Map<String, AnnotationValue>> r = s.derive(List.of(a, b, c, d, nq), Map.of(
                a, Map.of("vep.gene", AnnotationValue.present("CYP2C19")),
                b, Map.of("vep.gene", AnnotationValue.present("cyp2c19")),
                c, Map.of("vep.gene", AnnotationValue.present("CASQ2")),
                d, Map.of("vep.gene", AnnotationValue.present("SUMIDO"))));

        assertThat(calls).hasSize(3); // CYP2C19 uma vez, CASQ2, SUMIDO
        assertThat(calls.get(0).toString()).isEqualTo(
                "https://api.clinpgx.org/v1/data/clinicalAnnotation?location.genes.symbol=CYP2C19&view=base");
        Map<String, AnnotationValue> m = r.get(a);
        assertThat(m.get("clinpgx.n_clinical_annotations").value()).isEqualTo("77");
        assertThat(m.get("clinpgx.best_level").value()).isEqualTo("1A");
        assertThat(m.get("clinpgx.url").value()).isEqualTo("https://www.clinpgx.org/gene/PA124");
        String[] drugs = m.get("clinpgx.drugs").value().split("\\|");
        assertThat(drugs).hasSize(ClinPgxSource.MAX_DRUGS);
        // os 14 remedios com nivel 1A vem primeiro, em ordem alfabetica
        assertThat(drugs[0]).isEqualTo("amitriptyline");
        assertThat(drugs).contains("clopidogrel", "voriconazole", "omeprazole");
        assertThat(r.get(b)).isEqualTo(m);
        assertThat(s.info().version()).isEqualTo("2026-12-18");
        assertThat(s.info().license()).isEqualTo("CC BY-SA 4.0");

        for (String f : ClinPgxSource.FIELDS) {
            assertThat(r.get(c).get(f).status()).isEqualTo(Status.ABSENT);
            assertThat(r.get(d).get(f).status()).isEqualTo(Status.ABSENT);
            assertThat(r.get(nq).get(f).status()).isEqualTo(Status.NOT_QUERIED);
        }
    }

    @Test
    void falhaDeRedeViraErroSemRepetirAConsulta() {
        List<URI> calls = new ArrayList<>();
        ClinPgxSource s = new ClinPgxSource(uri -> {
            calls.add(uri);
            throw new IOException("HTTP 503 " + uri);
        });
        VariantKey a = VariantKey.parse("GRCh38:10:94781859:G:A");
        Map<VariantKey, Map<String, AnnotationValue>> up = Map.of(a, Map.of("vep.gene", AnnotationValue.present("CYP2C19")));
        assertThat(s.derive(List.of(a), up).get(a).get("clinpgx.best_level").status()).isEqualTo(Status.ERROR);
        s.derive(List.of(a), up);
        assertThat(calls).hasSize(1);
    }
}
