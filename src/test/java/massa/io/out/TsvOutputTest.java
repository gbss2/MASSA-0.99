package massa.io.out;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TsvOutputTest {
    @Test
    void colunasCertasESemNull(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("saida.tsv");
        try (MassaStore s = OutputFixture.open(dir)) {
            TsvOutput.write(s, OutputFixture.create(s), out);
        }
        List<String> lines = Files.readAllLines(out);
        List<String> data = lines.stream().filter(l -> !l.startsWith("#")).toList();
        assertThat(lines).contains(TsvOutput.LEGEND);
        assertThat(lines.get(lines.indexOf(TsvOutput.LEGEND) + 1))
                .isEqualTo("vkey\tchrom\tpos\tref\talt\tinput_id\tfilter\tqual\tgenotype\tclinvar.clnsig\tclinvar.condition");
        assertThat(data).hasSize(4).allSatisfy(l -> assertThat(l.split("\t", -1)).hasSize(11));
        assertThat(data.get(1)).startsWith("GRCh38:1:200:C:T\t1\t200").endsWith("\t.\t" + OutputFixture.EVIL);
        assertThat(data.get(3)).endsWith("\tNQ\tERR");
        assertThat(String.join("\n", lines)).doesNotContain("null");
    }
}
