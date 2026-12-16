package massa;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** O codigo legado do pacote padrao foi removido em M2-T09 e nao deve voltar. */
class NoLegacyTest {
    @Test
    void nenhumJavaNoPacotePadrao() throws IOException {
        try (Stream<Path> s = Files.list(Path.of("src/main/java"))) {
            List<Path> legacy = s.filter(p -> p.toString().endsWith(".java")).toList();
            assertThat(legacy).isEmpty();
        }
    }
}
