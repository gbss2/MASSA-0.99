package massa.store;

import massa.core.VariantKey;

/** Uma variante de entrada ja normalizada. */
public record VariantRow(VariantKey key, String inputId, String filter, Double qual, String genotype) {}
