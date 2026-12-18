package massa.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import massa.core.GenomeBuild;
import massa.store.MassaStore;
import massa.store.RunRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VariantQueryTest {
    @TempDir Path dir;

    /** n variantes sinteticas: genes alternados BRCA1/TP53, AF so nas pares, rank = i. */
    static String fill(MassaStore store, int n) throws Exception {
        String run = store.beginRun(new RunRecord("t", GenomeBuild.GRCH38, "x.vcf", "0", "{}"));
        Connection c = store.connection();
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO variant SELECT '" + run + "', 'GRCh38:1:' || i || ':A:G', '1', i, 'A', 'G',"
                    + " CASE WHEN i = 1 THEN 'rs123' END, 'PASS', 50, NULL FROM range(1, " + (n + 1) + ") t(i)");
            st.execute("INSERT INTO annotation SELECT '" + run + "', 'GRCh38:1:' || i || ':A:G', 'vep', 'vep.gene', 'PRESENT',"
                    + " CASE WHEN i % 2 = 0 THEN 'BRCA1' ELSE 'TP53' END FROM range(1, " + (n + 1) + ") t(i)");
            st.execute("INSERT INTO annotation SELECT '" + run + "', 'GRCh38:1:' || i || ':A:G', 'gnomad', 'gnomad.af',"
                    + " CASE WHEN i % 2 = 0 THEN 'PRESENT' ELSE 'ABSENT' END, CASE WHEN i % 2 = 0 THEN CAST(i / 1e6 AS VARCHAR) END"
                    + " FROM range(1, " + (n + 1) + ") t(i)");
            st.execute("INSERT INTO ranking SELECT '" + run + "', 'GRCh38:1:' || i || ':A:G', i, 1.0 - i / " + (n + 1.0) + ","
                    + " '[{\"name\":\"rarity\",\"value\":1,\"weight\":0.2,\"contribution\":0.2}]', '[\"phenotype\"]' FROM range(1, " + (n + 1) + ") t(i)");
            st.execute("INSERT INTO classification SELECT '" + run + "', 'GRCh38:1:' || i || ':A:G', i % 5,"
                    + " CASE WHEN i % 5 = 0 THEN 'Benign' ELSE 'Uncertain significance' END, 'sugestao' FROM range(1, " + (n + 1) + ") t(i)");
            st.execute("INSERT INTO filter_result SELECT '" + run + "', 'GRCh38:1:' || i || ':A:G', i % 3 <> 0, NULL FROM range(1, " + (n + 1) + ") t(i)");
            st.execute("INSERT INTO evidence VALUES ('" + run + "', 'GRCh38:1:1:A:G', 'PM2', true, 'SUPPORTING', 'APPLIED', 1,"
                    + " 'ausente no gnomAD', 'gnomad:4.1')");
            st.execute("INSERT INTO annotation VALUES ('" + run + "', 'GRCh38:1:1:A:G', 'clinvar', 'clinvar.allele_id', 'PRESENT', '15041')");
        }
        return run;
    }

    static Map<String, String> q(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    @Test void paginacaoDevolveTotalELimites() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("m.duckdb"))) {
            String run = fill(s, 120);
            VariantQuery vq = new VariantQuery(s.connection(), run);
            JsonNode p1 = vq.page(VariantQuery.Params.parse(q()));
            assertThat(p1.get("total").asLong()).isEqualTo(120);
            assertThat(p1.get("rows")).hasSize(50);
            assertThat(p1.get("rows").get(0).get("rank").asInt()).isEqualTo(1);
            JsonNode p3 = vq.page(VariantQuery.Params.parse(q("page", "3", "size", "50")));
            assertThat(p3.get("rows")).hasSize(20);
            assertThat(p3.get("rows").get(0).get("rank").asInt()).isEqualTo(101);
            JsonNode desc = vq.page(VariantQuery.Params.parse(q("sort", "af", "dir", "desc", "size", "1")));
            assertThat(desc.get("rows").get(0).get("af").asText()).isEqualTo("0.00012");
            JsonNode r2 = p1.get("rows").get(0);
            assertThat(r2.get("af").get("status").asText()).isEqualTo("ABSENT");
            assertThat(r2.get("clinvar").get("status").asText()).isEqualTo("NOT_QUERIED");
            assertThat(vq.page(VariantQuery.Params.parse(q("passed", "true"))).get("total").asLong()).isEqualTo(80);
            assertThat(vq.page(VariantQuery.Params.parse(q("class", "Benign"))).get("total").asLong()).isEqualTo(24);
            assertThat(vq.page(VariantQuery.Params.parse(q("min_score", "0.5"))).get("total").asLong()).isEqualTo(60);
            assertThatThrownBy(() -> VariantQuery.Params.parse(q("size", "501"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> VariantQuery.Params.parse(q("page", "0"))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void sortForaDaListaEInvalido() {
        assertThatThrownBy(() -> VariantQuery.Params.parse(q("sort", "score; DROP TABLE variant")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("sort invalido");
        assertThatThrownBy(() -> VariantQuery.Params.parse(q("dir", "up"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void filtroPorGeneSemDiferenciarCaixa() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("m.duckdb"))) {
            String run = fill(s, 120);
            VariantQuery vq = new VariantQuery(s.connection(), run);
            JsonNode r = vq.page(VariantQuery.Params.parse(q("gene", "brca1", "size", "500")));
            assertThat(r.get("total").asLong()).isEqualTo(60);
            r.get("rows").forEach(row -> assertThat(row.get("gene").asText()).isEqualTo("BRCA1"));
            assertThat(vq.page(VariantQuery.Params.parse(q("gene", "' OR 1=1 --"))).get("total").asLong()).isZero();
        }
    }

    @Test void detalheDeVarianteInexistenteEVazioEExistenteTemEvidenciasELinks() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("m.duckdb"))) {
            String run = fill(s, 3);
            s.connection().createStatement().execute("INSERT INTO llm_literature VALUES ('" + run
                    + "', 'GRCh38:1:1:A:G', 'afirmacao', '90000001,javascript:x', true, 'RASCUNHO')");
            VariantQuery vq = new VariantQuery(s.connection(), run);
            assertThat(vq.detail("GRCh38:1:999:A:G")).isEmpty();
            JsonNode lit = vq.detail("GRCh38:1:1:A:G").orElseThrow().get("literature");
            assertThat(lit).hasSize(1);
            assertThat(lit.get(0).get("pmids")).hasSize(1);
            assertThat(lit.get(0).get("status").asText()).isEqualTo("RASCUNHO");
            JsonNode d = vq.detail("GRCh38:1:1:A:G").orElseThrow();
            assertThat(d.get("evidence").get(0).get("code").asText()).isEqualTo("PM2");
            assertThat(d.get("evidence").get(0).get("source_ids").get(0).asText()).isEqualTo("gnomad:4.1");
            assertThat(d.get("ranking").get("explain").asText()).startsWith("rank 1; score").contains("phenotype ausente");
            assertThat(d.get("annotations").get("vep").get("fields").get("vep.gene").asText()).isEqualTo("TP53");
            assertThat(d.get("links").get("clinvar").asText()).isEqualTo("https://www.ncbi.nlm.nih.gov/clinvar/?term=15041%5Balleleid%5D");
            assertThat(d.get("links").get("gnomad").asText()).isEqualTo("https://gnomad.broadinstitute.org/variant/1-1-A-G?dataset=gnomad_r4");
            assertThat(d.get("links").get("dbsnp").asText()).endsWith("/snp/rs123");
            assertThat(d.get("classification").get("disclaimer").asText()).isEqualTo("sugestao");
        }
    }

    @Tag("slow")
    @Test void paginaUmCom100MilVariantesEmMenosDeUmSegundo() throws Exception {
        try (MassaStore s = MassaStore.open(dir.resolve("m.duckdb"))) {
            String run = fill(s, 100_000);
            VariantQuery vq = new VariantQuery(s.connection(), run);
            vq.page(VariantQuery.Params.parse(q()));
            long t0 = System.nanoTime();
            JsonNode p = vq.page(VariantQuery.Params.parse(q("sort", "score", "dir", "desc")));
            long ms = (System.nanoTime() - t0) / 1_000_000;
            assertThat(p.get("total").asLong()).isEqualTo(100_000);
            assertThat(ms).isLessThan(1000);
        }
    }
}
