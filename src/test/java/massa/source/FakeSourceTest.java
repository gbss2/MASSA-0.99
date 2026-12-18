package massa.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.AnnotationValue.Status;
import massa.core.VariantKey;
import org.junit.jupiter.api.Test;

class FakeSourceTest {
    @Test
    void loteDevolveTodosOsCamposParaCadaChave() throws Exception {
        VariantKey conhecida = VariantKey.parse("GRCh38:19:44908684:T:C");
        VariantKey desconhecida = VariantKey.parse("GRCh38:1:100:A:G");
        List<String> fields = List.of("fake.gene", "fake.sig");
        try (FakeSource src = new FakeSource(Map.of(conhecida, Map.of("fake.gene", "APOE")), fields)) {
            Map<VariantKey, Map<String, AnnotationValue>> r = src.annotate(List.of(conhecida, desconhecida));
            assertThat(r).containsOnlyKeys(conhecida, desconhecida);
            for (Map<String, AnnotationValue> row : r.values()) {
                assertThat(row).containsOnlyKeys(fields);
            }
            assertThat(r.get(conhecida).get("fake.gene").render()).isEqualTo("APOE");
            assertThat(r.get(conhecida).get("fake.sig").status()).isEqualTo(Status.ABSENT);
            assertThat(r.get(desconhecida).get("fake.gene").status()).isEqualTo(Status.ABSENT);
        }
    }
}
