package massa.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PayloadGuardTest {
    private final PayloadGuard guard = new PayloadGuard(Set.of("APOE", "BRCA1")::contains, Set.of("HP:0001250")::contains,
            List.of("NA12878", "PAI-01"), List.of("/dados/pacientes/joao_silva.vcf.gz"));

    private ExternalPayload payload(List<String> snippets) {
        return new ExternalPayload("APOE", "NM_000041.4:c.388T>C", "p.Cys130Arg", "missense_variant",
                "GRCh38:19:44908684:T:C", List.of("HP:0001250"),
                List.of(new ExternalPayload.Evidence("PM2_Supporting", "ausente no gnomAD")), snippets);
    }

    @Test void pedidoLivreParaClienteExternoELancaExcecao() {
        FakeLlmClient externo = new FakeLlmClient(false, "{}");
        GuardedLlmClient c = new GuardedLlmClient(externo, guard);
        assertThatThrownBy(() -> c.complete(new LlmRequest("sis", "paciente com convulsoes", null, 10)))
                .isInstanceOf(SecurityException.class).hasMessage("payload externo nao autorizado");
        // pedido com os mesmos valores de um emitido, mas criado fora do guarda, tambem e recusado
        LlmRequest emitido = guard.externalRequest(payload(List.of()), "sis", null, 10);
        LlmRequest copia = new LlmRequest(emitido.system(), emitido.user(), null, 10);
        assertThatThrownBy(() -> c.complete(copia)).isInstanceOf(SecurityException.class);
        assertThat(externo.requests()).isEmpty();
    }

    @Test void payloadValidoPassaUmaVezSo() throws Exception {
        FakeLlmClient externo = new FakeLlmClient(false, "{}", "{}");
        GuardedLlmClient c = new GuardedLlmClient(externo, guard);
        LlmRequest r = guard.externalRequest(payload(List.of("[PMID:1] APOE Cys130Arg e Alzheimer")), "sis", "{}", 10);
        assertThat(c.complete(r).text()).isEqualTo("{}");
        assertThat(externo.requests()).hasSize(1);
        assertThatThrownBy(() -> c.complete(r)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> guard.externalRequest(new ExternalPayload("GENEX", null, null, null,
                "GRCh38:1:3:G:A", List.of(), List.of(), List.of()), "sis", null, 10))
                .hasMessageContaining("HGNC");
        assertThatThrownBy(() -> new ExternalPayload("APOE", "texto livre do prontuario", null, null,
                "GRCh38:1:3:G:A", List.of(), List.of(), List.of())).isInstanceOf(SecurityException.class);
    }

    @Test void textoComIdDeAmostraOuDadoPessoalELancaExcecao() {
        assertThatThrownBy(() -> guard.externalRequest(payload(List.of("amostra NA12878 sequenciada")), "s", null, 10))
                .hasMessageContaining("ID de amostra");
        assertThatThrownBy(() -> guard.externalRequest(payload(List.of("ver joao_silva.vcf.gz")), "s", null, 10))
                .hasMessageContaining("arquivo de entrada");
        assertThatThrownBy(() -> guard.externalRequest(payload(List.of("CPF 123.456.789-00")), "s", null, 10))
                .hasMessageContaining("CPF");
        assertThatThrownBy(() -> guard.externalRequest(payload(List.of("contato a@b.com")), "s", null, 10))
                .hasMessageContaining("e-mail");
        assertThatThrownBy(() -> guard.externalRequest(payload(List.of("nascido em 01/02/1990")), "s", null, 10))
                .hasMessageContaining("data");
        assertThatThrownBy(() -> guard.externalRequest(payload(List.of("tambem GRCh38:1:3:G:A")), "s", null, 10))
                .hasMessageContaining("mais de uma variante");
        // NA128780 nao e o ID NA12878
        assertThat(guard.externalRequest(payload(List.of("NA128780")), "s", null, 10)).isNotNull();
    }

    @Test void clienteLocalAceitaTextoLivre() throws Exception {
        FakeLlmClient local = new FakeLlmClient(true, "{\"terms\":[]}");
        GuardedLlmClient c = new GuardedLlmClient(local, guard);
        assertThat(c.complete(new LlmRequest("sis", "NA12878, nascido em 01/02/1990, convulsoes", null, 10)).text())
                .isEqualTo("{\"terms\":[]}");
    }

    @Test void agentesNaoReferenciamOClienteConcretoNemOGuardaDesligavel() throws Exception {
        Path agents = Path.of("src/main/java/massa/llm/agent");
        if (Files.isDirectory(agents)) {
            try (Stream<Path> files = Files.walk(agents)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    String src = Files.readString(f);
                    assertThat(src).as(f.toString()).doesNotContain("OpenAiCompatibleClient");
                }
            }
        }
        assertThat(Files.readString(Path.of("src/main/java/massa/llm/PayloadGuard.java"))).doesNotContainIgnoringCase("disable");
    }
}
