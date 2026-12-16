package massa.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import massa.core.GenomeBuild;
import massa.source.AccessMode;
import massa.source.SourceInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunManifestTest {
    @TempDir Path dir;

    @Test
    void jsonECabecalho() throws Exception {
        Path in = Files.writeString(dir.resolve("rs.txt"), "abc");
        try (MassaStore s = MassaStore.open(dir.resolve("m.duckdb"))) {
            String run = s.beginRun(new RunRecord("0.99.1", GenomeBuild.GRCH38, in.toString(), RunManifest.sha256(in), "{}"));
            s.addSource(run, new SourceInfo("clinvar", "20261102", LocalDate.of(2026, 11, 2), AccessMode.FILE, "Public domain (NCBI)", null));
            s.addSource(run, new SourceInfo("dbsnp", "157", null, AccessMode.API, null, null));
            s.finishRun(run, "DONE");

            RunManifest m = RunManifest.load(s, run);
            assertThat(m.inputSha256()).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
            assertThat(m.toJson()).contains("\"name\":\"clinvar\"", "\"name\":\"dbsnp\"", "\"status\":\"DONE\"");
            assertThat(m.toHeaderLines("##")).hasSize(3 + 2)
                    .contains("##MASSA_source=clinvar|20261102|2026-11-02|FILE|Public domain (NCBI)",
                              "##MASSA_build=GRCh38", "##MASSA_run=" + run);
        }
    }
}
