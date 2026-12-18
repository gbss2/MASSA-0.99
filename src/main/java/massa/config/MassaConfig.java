package massa.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import massa.prioritize.MassaYaml;

/** Configuracao efetiva: default.yaml do JAR com o arquivo do usuario sobreposto chave a chave. */
public final class MassaConfig {
    public static final String DEFAULT = "/massa/config/default.yaml";

    private MassaConfig() {}

    public static Map<String, Object> load(Path yamlOrNull) throws IOException {
        Map<String, Object> base = MassaYaml.resource(DEFAULT);
        if (yamlOrNull == null) return base;
        Map<String, Object> user = MassaYaml.load(Files.newInputStream(yamlOrNull));
        return merge(base, user, "");
    }

    /** Mescla recursiva; chave do usuario que nao existe no padrao e erro, listando as validas. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> merge(Map<String, Object> base, Map<String, Object> user, String path) {
        Map<String, Object> out = new LinkedHashMap<>(base);
        for (Map.Entry<String, Object> e : user.entrySet()) {
            String key = e.getKey();
            String full = path.isEmpty() ? key : path + "." + key;
            if (!base.containsKey(key)) {
                throw new IllegalArgumentException("chave de configuracao desconhecida: " + full + " (validas em "
                        + (path.isEmpty() ? "raiz" : path) + ": " + String.join(", ", new TreeSet<>(base.keySet())) + ")");
            }
            Object b = base.get(key);
            Object u = e.getValue();
            if (b instanceof Map<?, ?> bm && u instanceof Map<?, ?> um) {
                out.put(key, merge((Map<String, Object>) bm, (Map<String, Object>) um, full));
            } else if (b instanceof Map<?, ?>) {
                throw new IllegalArgumentException("'" + full + "' deve ser um bloco no YAML");
            } else {
                out.put(key, u);
            }
        }
        return out;
    }
}
