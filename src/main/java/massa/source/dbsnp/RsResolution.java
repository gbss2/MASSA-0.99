package massa.source.dbsnp;

import java.util.List;
import massa.core.RsId;
import massa.core.VariantKey;

/** Resultado de resolver um rsID: id atual (apos fusao), variantes e avisos. */
public record RsResolution(RsId queried, RsId current, List<VariantKey> keys, List<String> warnings) {
    public RsResolution {
        keys = List.copyOf(keys);
        warnings = List.copyOf(warnings);
    }

    public boolean merged() { return !queried.equals(current); }
}
