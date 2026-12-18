package massa.io.out;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JsonlOutputTest {
    @Test
    void cadaLinhaEJsonValido(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("saida.jsonl");
        try (MassaStore s = OutputFixture.open(dir)) {
            JsonlOutput.write(s, OutputFixture.create(s), out);
        }
        List<String> lines = Files.readAllLines(out);
        assertThat(lines).hasSize(4);
        ObjectMapper m = new ObjectMapper();
        JsonNode head = m.readTree(lines.get(0));
        assertThat(head.at("/manifest/sources/0/name").asText()).isEqualTo("clinvar");
        JsonNode a = m.readTree(lines.get(2));
        assertThat(a.get("vkey").asText()).isEqualTo("GRCh38:2:100:A:G");
        assertThat(a.at("/annotations/clinvar/clinvar.clnsig/status").asText()).isEqualTo("PRESENT");
        assertThat(a.at("/annotations/clinvar/clinvar.clnsig/value").asText()).isEqualTo("Pathogenic; drug response");
        JsonNode c = m.readTree(lines.get(3));
        assertThat(c.at("/annotations/clinvar/clinvar.condition/status").asText()).isEqualTo("ERROR");
        assertThat(c.has("genotype")).isFalse();
        assertThat(String.join("\n", lines)).doesNotContain("null");
    }
}
