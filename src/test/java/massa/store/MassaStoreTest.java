package massa.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.source.AccessMode;
import massa.source.SourceInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MassaStoreTest {
    @TempDir Path dir;

    private static long count(MassaStore s, String sql) throws Exception {
        try (Statement st = s.connection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    void gravaEReabre() throws Exception {
        Path db = dir.resolve("massa.duckdb");
        VariantKey a = VariantKey.parse("GRCh38:1:100:A:G");
        VariantKey b = VariantKey.parse("GRCh38:2:200:C:T");
        VariantKey c = VariantKey.parse("GRCh38:X:300:G:GA");
        String runId;
        try (MassaStore s = MassaStore.open(db)) {
            runId = s.beginRun(new RunRecord("0.99.1", GenomeBuild.GRCH38, "rs.txt", "abc", "{}"));
            s.addSource(runId, new SourceInfo("fake", "1", LocalDate.of(2026, 1, 1), AccessMode.FILE, "test", null));
            s.insertVariants(runId, List.of(
                    new VariantRow(a, "rs1", "PASS", 50.0, "0/1"),
                    new VariantRow(b, "rs2", null, null, null),
                    new VariantRow(c, null, null, null, null)));
            Map<VariantKey, Map<String, AnnotationValue>> m = new LinkedHashMap<>();
            Map<String, AnnotationValue> ra = new LinkedHashMap<>();
            ra.put("f.sig", AnnotationValue.present("Pathogenic"));
            ra.put("f.gene", AnnotationValue.absent());
            Map<String, AnnotationValue> rb = new LinkedHashMap<>();
            rb.put("f.sig", AnnotationValue.notQueried());
            rb.put("f.gene", AnnotationValue.error("timeout"));
            Map<String, AnnotationValue> rc = new LinkedHashMap<>();
            rc.put("f.sig", AnnotationValue.present("Benign"));
            rc.put("f.gene", AnnotationValue.absent());
            m.put(a, ra);
            m.put(b, rb);
            m.put(c, rc);
            s.insertAnnotations(runId, "fake", m);
            s.finishRun(runId, "DONE");
        }
        try (MassaStore s = MassaStore.open(db)) {
            assertThat(count(s, "SELECT count(*) FROM variant")).isEqualTo(3);
            assertThat(count(s, "SELECT count(*) FROM annotation")).isEqualTo(6);
            assertThat(count(s, "SELECT count(DISTINCT status) FROM annotation")).isEqualTo(4);
            assertThat(count(s, "SELECT count(*) FROM annotation WHERE status <> 'PRESENT' AND value IS NOT NULL")).isZero();
            assertThat(count(s, "SELECT count(*) FROM annotation WHERE status = 'PRESENT' AND value IS NULL")).isZero();
            assertThat(count(s, "SELECT count(*) FROM run WHERE status = 'DONE' AND finished_at IS NOT NULL")).isEqualTo(1);
            assertThat(count(s, "SELECT count(*) FROM run_source")).isEqualTo(1);
        }
    }
}
