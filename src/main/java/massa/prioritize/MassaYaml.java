package massa.prioritize;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Leitura segura de YAML (sem tipos arbitrarios) e acesso tipado a blocos aninhados. */
public final class MassaYaml {
    private MassaYaml() {}

    @SuppressWarnings("unchecked")
    public static Map<String, Object> load(InputStream in) throws IOException {
        if (in == null) throw new IOException("YAML ausente");
        try (in) {
            Object o = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
            if (!(o instanceof Map<?, ?>)) throw new IOException("YAML nao e um mapa");
            return (Map<String, Object>) o;
        }
    }

    public static Map<String, Object> resource(String path) throws IOException {
        return load(MassaYaml.class.getResourceAsStream(path));
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Map<String, Object> m, String key) {
        Object o = m.get(key);
        if (!(o instanceof Map<?, ?>)) throw new IllegalArgumentException("bloco '" + key + "' ausente ou invalido no YAML");
        return (Map<String, Object>) o;
    }

    public static double num(Map<String, Object> m, String key) {
        Object o = m.get(key);
        if (!(o instanceof Number n)) throw new IllegalArgumentException("'" + key + "' deve ser numero no YAML");
        return n.doubleValue();
    }

    public static boolean bool(Map<String, Object> m, String key, boolean dflt) {
        Object o = m.get(key);
        return o instanceof Boolean b ? b : dflt;
    }

    public static List<String> strings(Map<String, Object> m, String key) {
        Object o = m.get(key);
        if (!(o instanceof List<?> l)) throw new IllegalArgumentException("'" + key + "' deve ser lista no YAML");
        return l.stream().map(String::valueOf).toList();
    }
}
