package massa.io.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import massa.store.MassaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ParquetOutputTest {
    @Test
    void exportaERele(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("saida.parquet");
        try (MassaStore s = OutputFixture.open(dir)) {
            String run = OutputFixture.create(s);
            ParquetOutput.write(s, run, out);
            try (Statement st = s.connection().createStatement();
                 ResultSet rs = st.executeQuery("SELECT count(*), count(DISTINCT vkey) FROM read_parquet('" + out + "')")) {
                rs.next();
                assertThat(rs.getLong(1)).isEqualTo(6);
                assertThat(rs.getLong(2)).isEqualTo(3);
            }
            assertThatThrownBy(() -> ParquetOutput.write(s, "x'; DROP TABLE run; --", out)).hasMessageContaining("run_id invalido");
            assertThatThrownBy(() -> ParquetOutput.write(s, run, dir.resolve("a'b.parquet"))).hasMessageContaining("aspas");
        }
        assertThat(dir.resolve("saida.parquet.manifest.json")).content().contains("\"run_id\"");
    }
}
