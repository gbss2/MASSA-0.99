package massa.prioritize;

import java.util.LinkedHashMap;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.io.out.StoredVariants;

/** Leitura dos campos anotados de uma variante (todas as fontes juntas, pelo nome completo do campo). */
public final class VariantView {
    private final String vkey;
    private final String chrom;
    private final int pos;
    private final String ref;
    private final String alt;
    private final String filter;
    private final Double qual;
    private final Map<String, AnnotationValue> fields;
    private final Map<String, String> sourceOfField;

    public VariantView(String vkey, String chrom, int pos, String ref, String alt, String filter, Double qual,
                       Map<String, AnnotationValue> fields, Map<String, String> sourceOfField) {
        this.vkey = vkey;
        this.chrom = chrom;
        this.pos = pos;
        this.ref = ref;
        this.alt = alt;
        this.filter = filter;
        this.qual = qual;
        this.fields = Map.copyOf(fields);
        this.sourceOfField = Map.copyOf(sourceOfField);
    }

    public static VariantView of(StoredVariants.Stored s) {
        Map<String, AnnotationValue> f = new LinkedHashMap<>();
        Map<String, String> src = new LinkedHashMap<>();
        s.annotations().forEach((source, m) -> m.forEach((field, v) -> {
            f.put(field, v);
            src.put(field, source);
        }));
        return new VariantView(s.vkey(), s.chrom(), s.pos(), s.ref(), s.alt(), s.filter(), s.qual(), f, src);
    }

    /** Para testes: so os campos, com FILTER e QUAL dados. */
    public static VariantView of(String vkey, String filter, Double qual, Map<String, AnnotationValue> fields) {
        String[] p = vkey.split(":");
        Map<String, String> src = new LinkedHashMap<>();
        fields.keySet().forEach(k -> src.put(k, k.contains(".") ? k.substring(0, k.indexOf('.')) : k));
        return new VariantView(vkey, p[1], Integer.parseInt(p[2]), p[3], p[4], filter, qual, fields, src);
    }

    public String vkey() { return vkey; }
    public String chrom() { return chrom; }
    public int pos() { return pos; }
    public String ref() { return ref; }
    public String alt() { return alt; }
    public String filter() { return filter; }
    public Double qual() { return qual; }

    /** Valor do campo; campo de fonte que nao rodou = NOT_QUERIED. */
    public AnnotationValue get(String field) {
        AnnotationValue v = fields.get(field);
        return v == null ? AnnotationValue.notQueried() : v;
    }

    public boolean present(String field) { return get(field).status() == AnnotationValue.Status.PRESENT; }

    /** Valor numerico de um campo PRESENT (o primeiro de uma lista separada por virgula), ou null. */
    public Double number(String field) {
        AnnotationValue v = get(field);
        if (v.status() != AnnotationValue.Status.PRESENT) return null;
        String s = v.value().split("[,|]")[0].trim();
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Fonte que gravou o campo, ou null. */
    public String sourceOf(String field) { return sourceOfField.get(field); }
}
