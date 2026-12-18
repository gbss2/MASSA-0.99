package massa.io.out;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.source.AccessMode;
import massa.source.SourceInfo;
import massa.store.MassaStore;
import massa.store.RunRecord;
import massa.store.VariantRow;

/** Banco com 3 variantes e os 4 estados de anotacao, para os testes de saida. */
final class OutputFixture {
    static final String EVIL = "<script>alert(1)</script>";

    private OutputFixture() {}

    static String create(MassaStore s) throws Exception {
        String run = s.beginRun(new RunRecord("teste", GenomeBuild.GRCH38, "entrada.vcf", "abc", "{}"));
        s.addSource(run, new SourceInfo("clinvar", "20261102", LocalDate.of(2026, 11, 2), AccessMode.FILE, "dominio publico",
                "https://www.ncbi.nlm.nih.gov/clinvar/"));
        VariantKey a = VariantKey.parse("GRCh38:2:100:A:G");
        VariantKey b = VariantKey.parse("GRCh38:1:200:C:T");
        VariantKey c = VariantKey.parse("GRCh38:X:5:G:GA");
        s.insertVariants(run, List.of(
                new VariantRow(a, "rs1", "PASS", 30.0, "0/1"),
                new VariantRow(b, null, "LowQual;q10", null, "1/1"),
                new VariantRow(c, "v3", null, 12.5, null)));
        s.insertAnnotations(run, "clinvar", Map.of(
                a, Map.of("clinvar.clnsig", AnnotationValue.present("Pathogenic; drug response"),
                        "clinvar.condition", AnnotationValue.present("a b;c=d,e%f")),
                b, Map.of("clinvar.clnsig", AnnotationValue.absent(), "clinvar.condition", AnnotationValue.present(EVIL)),
                c, Map.of("clinvar.clnsig", AnnotationValue.notQueried(), "clinvar.condition", AnnotationValue.error("timeout"))));
        s.finishRun(run, "DONE");
        return run;
    }

    static MassaStore open(Path dir) throws Exception {
        return MassaStore.open(dir.resolve("t.duckdb"));
    }
}
