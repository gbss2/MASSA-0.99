package massa.io;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import massa.core.VariantKey;
import massa.pipeline.VariantInput;
import massa.store.VariantRow;
import org.junit.jupiter.api.Test;

class RegionFilterInputTest {
    @Test
    void repassaSoAsQueSobrepoem() throws Exception {
        List<VariantRow> rows = new ArrayList<>();
        for (String k : List.of("GRCh38:1:4:C:T", "GRCh38:1:5:A:T", "GRCh38:1:6:C:T", "GRCh38:1:7:A:T", "GRCh38:1:3:GCA:G")) {
            rows.add(new VariantRow(VariantKey.parse(k), null, null, null, null));
        }
        VariantInput base = new VariantInput() {
            @Override public Iterator<VariantRow> iterator() { return rows.iterator(); }
            @Override public String describe() { return "lista"; }
        };
        RegionFilterInput f = new RegionFilterInput(base, BedRegionsTest.painel());
        List<String> kept = new ArrayList<>();
        f.iterator().forEachRemaining(r -> kept.add(r.key().toString()));
        assertThat(kept).containsExactly("GRCh38:1:5:A:T", "GRCh38:1:6:C:T", "GRCh38:1:3:GCA:G");
        assertThat(f.discarded()).isEqualTo(2);
    }
}
