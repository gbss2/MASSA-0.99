package massa.store;

import java.util.List;
import massa.core.VariantKey;

/**
 * Uma variante de entrada ja normalizada. genotype e o da amostra principal; calls traz as amostras
 * do pedigree (vazia quando nao ha --ped).
 */
public record VariantRow(VariantKey key, String inputId, String filter, Double qual, String genotype, List<SampleCall> calls) {
    public VariantRow {
        calls = calls == null ? List.of() : List.copyOf(calls);
    }

    public VariantRow(VariantKey key, String inputId, String filter, Double qual, String genotype) {
        this(key, inputId, filter, qual, genotype, List.of());
    }
}
