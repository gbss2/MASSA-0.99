package massa.io;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import massa.core.RsId;
import org.junit.jupiter.api.Test;

class RsListReaderTest {
    private static Path res(String name) throws Exception {
        return Path.of(RsListReaderTest.class.getResource("/rs/" + name).toURI());
    }

    @Test void arquivoLimpo() throws Exception {
        RsListReader.Result r = RsListReader.read(res("ok.txt"));
        assertThat(r.ids()).extracting(RsId::toString).containsExactly("rs123", "rs456", "rs789");
        assertThat(r.errors()).isEmpty();
    }

    @Test void arquivoSujo() throws Exception {
        RsListReader.Result r = RsListReader.read(res("sujo.txt"));
        assertThat(r.ids()).extracting(RsId::toString).containsExactly("rs123", "rs456", "rs99999999999");
        assertThat(r.errors()).extracting(LineError::lineNumber).containsExactly(4, 5);
    }
}
