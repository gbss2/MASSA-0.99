package massa.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.config.MassaConfig;
import massa.prioritize.CompositeScore;
import massa.prioritize.MassaYaml;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

/** Parte da configuracao editavel na tela (max_af, impactos, pesos), validada e gravada como YAML do usuario. */
final class WebConfig {
    static final List<String> IMPACTS = List.of("HIGH", "MODERATE", "LOW", "MODIFIER");

    private WebConfig() {}

    static Map<String, Object> defaults() throws IOException {
        Map<String, Object> root = MassaConfig.load(null);
        Map<String, Object> filters = MassaYaml.map(root, "filters");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("max_af", MassaYaml.num(MassaYaml.map(filters, "frequency"), "max_af"));
        out.put("impacts", MassaYaml.strings(MassaYaml.map(filters, "consequence"), "impacts"));
        out.put("weights", MassaYaml.map(MassaYaml.map(root, "ranking"), "weights"));
        return out;
    }

    /** JSON {max_af, impacts[], weights{}} -> config.yaml; valores fora da faixa sao IllegalArgumentException (400). */
    static Path writeYaml(String json, Path target) throws IOException {
        JsonNode n;
        try {
            n = new ObjectMapper().readTree(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("config nao e JSON valido");
        }
        Map<String, Object> filters = new LinkedHashMap<>();
        Map<String, Object> root = new LinkedHashMap<>();
        if (n.has("max_af")) {
            double af = n.get("max_af").asDouble(-1);
            if (!(af >= 0 && af <= 1)) throw new IllegalArgumentException("max_af deve estar entre 0 e 1");
            filters.put("frequency", Map.of("max_af", af));
        }
        if (n.has("impacts")) {
            List<String> imp = new ArrayList<>();
            for (JsonNode i : n.get("impacts")) {
                if (!IMPACTS.contains(i.asText())) throw new IllegalArgumentException("impacto desconhecido: " + i.asText());
                imp.add(i.asText());
            }
            filters.put("consequence", Map.of("impacts", imp));
        }
        if (!filters.isEmpty()) root.put("filters", filters);
        if (n.has("weights")) {
            Map<String, Object> w = new LinkedHashMap<>();
            var it = n.get("weights").fields();
            while (it.hasNext()) {
                var e = it.next();
                if (!CompositeScore.COMPONENTS.contains(e.getKey())) throw new IllegalArgumentException("peso desconhecido: " + e.getKey());
                double v = e.getValue().asDouble(-1);
                if (!(v >= 0 && v <= 1)) throw new IllegalArgumentException("peso de " + e.getKey() + " deve estar entre 0 e 1");
                w.put(e.getKey(), v);
            }
            root.put("ranking", Map.of("weights", w));
        }
        DumperOptions o = new DumperOptions();
        o.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        Files.writeString(target, new Yaml(o).dump(root));
        MassaConfig.load(target); // confere as chaves contra o default.yaml
        return target;
    }
}
