package massa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import massa.bench.FakeClinvar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class BenchCommandTest {
    @Test
    void imprimeUmaLinhaTsv(@TempDir Path dir) {
        Path vcf = dir.resolve("clinvar.vcf.gz");
        FakeClinvar.write(vcf, 2000, 1);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream old = System.out;
        int code;
        try {
            System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
            code = new CommandLine(new Main()).execute("bench", "--n", "300", "--sources", "clinvar",
                    "--clinvar", vcf.toString(), "--header");
        } finally {
            System.setOut(old);
        }
        assertThat(code).isZero();
        String[] lines = buf.toString(StandardCharsets.UTF_8).strip().split("\n");
        assertThat(lines).hasSize(2);
        assertThat(lines[0]).isEqualTo(BenchCommand.HEADER);
        String[] f = lines[1].split("\t");
        assertThat(f).hasSize(9);
        assertThat(f[0]).isEqualTo("300");
        assertThat(f[1]).isEqualTo("clinvar");
        assertThat(f[5]).isEqualTo("clinvar=0");
    }
}
