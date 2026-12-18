package massa.llm.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import massa.llm.CitationVerifier;
import massa.llm.FakeLlmClient;
import massa.llm.GuardedLlmClient;
import massa.llm.LlmAudit;
import massa.llm.LlmTables;
import massa.llm.PayloadGuard;
import massa.llm.tools.EuropePmcTool;
import massa.source.api.FakeHttp;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LiteratureAgentTest {
    @TempDir Path dir;
    static final String SEARCH_PREFIX = "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=";
    static final String ESUMMARY = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=";
    final LiteratureAgent.Query q = new LiteratureAgent.Query("r1", "GRCh38:19:44908684:T:C", "APOE",
            "NM_000041.4:c.388T>C", "NP_000032.1:p.Cys130Arg", "missense_variant");

    FakeHttp http(boolean withArticles) throws Exception {
        FakeHttp h = new FakeHttp();
        String search = withArticles ? FakeHttp.resource("/fixtures/europepmc/search.json")
                : "{\"hitCount\":0,\"resultList\":{\"result\":[]}}";
        h.gets.put(SEARCH_PREFIX + "GENE_PROTEIN%3AAPOE%20AND%20%22p.Cys130Arg%22&format=json&pageSize=10&resultType=core", search);
        // sem resultado na primeira busca, a ferramenta repete com a consulta livre
        h.gets.put(SEARCH_PREFIX + "APOE%20AND%20%22Cys130Arg%22&format=json&pageSize=10&resultType=core", search);
        for (String p : List.of("90000001", "90000002", "99999999")) {
            h.gets.put(ESUMMARY + p, FakeHttp.resource("/fixtures/europepmc/esummary-" + p + ".json"));
        }
        return h;
    }

    LiteratureAgent agent(FakeLlmClient llm, FakeHttp h, MassaStore store) {
        PayloadGuard guard = new PayloadGuard(s -> s.equals("APOE"), x -> false, List.of("NA12878"), List.of("entrada.vcf"));
        return new LiteratureAgent(new GuardedLlmClient(llm, guard), new LlmAudit(store), new EuropePmcTool(h),
                new CitationVerifier(h), 512);
    }

    @Test void pmidInventadoDescartaAAfirmacaoESemSuporteNaoEVerificada() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("a.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(false, "{\"claims\":["
                    + "{\"text\":\"Portadores tem risco aumentado de Alzheimer.\",\"pmids\":[\"90000001\"]},"
                    + "{\"text\":\"Afirmacao com PMID inventado.\",\"pmids\":[\"12345678\"]},"
                    + "{\"text\":\"Afeta o colesterol.\",\"pmids\":[\"90000002\"]}]}");
            var r = agent(llm, http(true), store).run(q);
            assertThat(r.status()).isEqualTo(LiteratureAgent.Status.DONE);
            assertThat(r.discarded()).isEqualTo(1);
            assertThat(r.claims()).extracting(LiteratureAgent.Claim::verified).containsExactly(true, false);
            assertThat(r.claims().get(0).pmids()).containsExactly("90000001");
            // so artigos com PMID e resumo entram; uma variante por pedido, e o pedido externo passou pelo guarda
            String sent = llm.requests().get(0).user();
            assertThat(sent).contains("[PMID:90000001]").contains("[PMID:90000002]").doesNotContain("90000003").doesNotContain("PPR1");
            LlmTables.saveLiterature(store, "r1", q.vkey(), r);
            try (var rs = store.connection().createStatement().executeQuery(
                    "SELECT count(*), min(status) FROM llm_literature WHERE run_id = 'r1'")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(2);
                assertThat(rs.getString(2)).isEqualTo("RASCUNHO");
            }
        }
    }

    @Test void semArtigosNaoChamaOModelo() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("b.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(false);
            var r = agent(llm, http(false), store).run(q);
            assertThat(r.status()).isEqualTo(LiteratureAgent.Status.NO_LITERATURE);
            assertThat(r.claims()).isEmpty();
            assertThat(llm.requests()).isEmpty();
            try (var rs = store.connection().createStatement().executeQuery("SELECT count(*) FROM llm_audit")) {
                rs.next();
                assertThat(rs.getInt(1)).isZero();
            }
        }
    }

    @Test void jsonInvalidoERejeitadoEAuditado() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("c.duckdb"))) {
            FakeLlmClient llm = new FakeLlmClient(true, "Claro! Aqui esta o resumo: APOE causa Alzheimer.");
            var r = agent(llm, http(true), store).run(q);
            assertThat(r.status()).isEqualTo(LiteratureAgent.Status.REJECTED);
            assertThat(r.rejectReason()).isEqualTo("JSON invalido");
            try (var rs = store.connection().createStatement().executeQuery(
                    "SELECT accepted, reject_reason, agent, vkey FROM llm_audit")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getBoolean(1)).isFalse();
                assertThat(rs.getString(2)).isEqualTo("JSON invalido");
                assertThat(rs.getString(3)).isEqualTo("literature");
                assertThat(rs.getString(4)).isEqualTo(q.vkey());
            }
        }
    }

    @Test void pmidInexistenteNoPubmedTambemEDescartado() throws Exception {
        try (MassaStore store = MassaStore.open(dir.resolve("d.duckdb"))) {
            FakeHttp h = http(true);
            h.gets.put(SEARCH_PREFIX + "GENE_PROTEIN%3AAPOE%20AND%20%22p.Cys130Arg%22&format=json&pageSize=10&resultType=core",
                    FakeHttp.resource("/fixtures/europepmc/search.json").replace("90000002", "99999999"));
            FakeLlmClient llm = new FakeLlmClient(true, "{\"claims\":[{\"text\":\"x\",\"pmids\":[\"99999999\"]}]}");
            var r = agent(llm, h, store).run(q);
            assertThat(r.claims()).isEmpty();
            assertThat(r.discarded()).isEqualTo(1);
        }
    }
}
