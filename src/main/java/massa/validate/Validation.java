package massa.validate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import massa.io.out.StoredVariants;
import massa.prioritize.CompositeScore;
import massa.prioritize.MassaYaml;
import massa.prioritize.VariantView;
import massa.prioritize.acmg.FrequencyRules;
import massa.prioritize.acmg.InSilicoRules;
import massa.prioritize.acmg.LofRules;
import massa.prioritize.acmg.PointsEngine;
import massa.store.MassaStore;

/**
 * Validacao de uma execucao contra rotulos (P/LP = positivo, B/LB = negativo). Para evitar
 * circularidade, nada do ClinVar entra no score: sem resgate por ClinVar e sem ClinvarContextRules.
 */
public final class Validation {
    public record Result(int positives, int negatives, double auroc, double auprc, Double recallAtK, int k, int unscored) {}

    private final PointsEngine points;
    private final CompositeScore scorer;

    public Validation(PointsEngine points, CompositeScore scorer) {
        this.points = points;
        this.scorer = scorer;
    }

    public static Validation defaults() throws IOException {
        Map<String, Object> cfg = MassaYaml.resource("/massa/config/default.yaml");
        PointsEngine pe = new PointsEngine(List.of(new FrequencyRules(FrequencyRules.Thresholds.from(cfg), Map.of()),
                new LofRules(), InSilicoRules.fromResource(Map.of())));
        return new Validation(pe, CompositeScore.from(cfg));
    }

    /** Arquivo TSV: vkey e rotulo (P, LP, B, LB); linhas vazias e com # sao ignoradas. */
    public static Map<String, Boolean> readLabels(Path tsv) throws IOException {
        Map<String, Boolean> out = new LinkedHashMap<>();
        int n = 0;
        for (String line : Files.readAllLines(tsv, StandardCharsets.UTF_8)) {
            n++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t");
            if (p.length < 2) throw new IOException("rotulos linha " + n + ": esperado 'vkey<TAB>rotulo'");
            String l = p[1].trim().toUpperCase(Locale.ROOT);
            switch (l) {
                case "P", "LP" -> out.put(p[0].trim(), true);
                case "B", "LB" -> out.put(p[0].trim(), false);
                default -> throw new IOException("rotulos linha " + n + ": rotulo invalido '" + p[1] + "'");
            }
        }
        return out;
    }

    Double score(VariantView v) {
        int pts = PointsEngine.classify(points.evaluate(v)).points();
        return scorer.compute(v, pts, null).score();
    }

    public Result run(MassaStore store, String runId, Map<String, Boolean> labels, boolean spikeIn, int k) throws Exception {
        List<Metrics.Scored> scored = new ArrayList<>();
        List<Double> background = new ArrayList<>();
        List<Double> causal = new ArrayList<>();
        int[] counts = new int[3];
        StoredVariants.forEach(store, runId, -1, s -> {
            Boolean label = labels.get(s.vkey());
            Double sc = score(VariantView.of(s));
            if (label == null || !label) background.add(sc);
            if (label == null) return;
            if (label) causal.add(sc);
            if (sc == null) {
                counts[2]++;
                return;
            }
            scored.add(new Metrics.Scored(sc, label));
            counts[label ? 0 : 1]++;
        });
        Double recall = spikeIn ? Metrics.recallAtK(SpikeIn.ranks(background, causal), k) : null;
        return new Result(counts[0], counts[1], Metrics.auroc(scored), Metrics.auprc(scored), recall, k, counts[2]);
    }
}
