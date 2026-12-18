package massa.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import massa.core.VariantNormalizer;
import massa.source.AnnotationSource;
import massa.source.FakeSource;
import massa.source.dbsnp.FixtureFetcher;
import massa.source.dbsnp.RsResolver;
import massa.store.MassaStore;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.io.TempDir;

class AgentPlatformTest {
    @TempDir Path dir;

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @RepeatedTest(10)
    void execucaoCompletaPelosAgentes(RepetitionInfo info) throws Exception {
        Path rs = Files.writeString(dir.resolve("rs.txt"), String.join("\n",
                "rs429358", "rs7412", "rs334", "rs6025", "rs1799963",
                "rs79776210", "rs12136778", "rs78183986", "rs79701786", "rs538831129") + "\n");
        AnnotationSource fake = new FakeSource(Map.of(), List.of("fake.x"));
        CoordinatorContext ctx = new CoordinatorContext(Map.of("fake", fake),
                new RsResolver(new FixtureFetcher(), new VariantNormalizer(null)));
        Messages.JobRequest job = new Messages.JobRequest(rs.toString(), "GRCh38",
                dir.resolve("out").toString(), List.of("fake"));

        long t0 = System.nanoTime();
        Messages.JobResult r = AgentPlatform.start(job, List.of(fake), ctx, freePort()).get(30, TimeUnit.SECONDS);
        assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - t0)).isLessThan(30);
        assertThat(r.status()).isEqualTo("DONE");
        try (MassaStore s = MassaStore.open(Path.of(r.dbPath()));
             Statement st = s.connection().createStatement();
             ResultSet q = st.executeQuery("SELECT count(*) FROM variant WHERE run_id = '" + r.runId() + "'")) {
            q.next();
            // respostas reais do dbSNP: rs334 e rs6025 tem 3 alelos alternativos cada (9 rsIDs -> 13 chaves);
            // rs538831129 foi fundido em rs11466445, repeticao GGC que exige o genoma e fica so no aviso
            assertThat(q.getLong(1)).isEqualTo(13);
        }
    }
}
