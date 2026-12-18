package massa.validate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Metricas de validacao implementadas aqui, sem biblioteca externa. */
public final class Metrics {
    private Metrics() {}

    /** Par (score, rotulo positivo?). */
    public record Scored(double score, boolean positive) {}

    /**
     * AUROC pela estatistica de Mann-Whitney: probabilidade de um positivo ter score maior que um
     * negativo; empates contam 1/2. NaN se faltar positivo ou negativo.
     */
    public static double auroc(List<Scored> data) {
        List<Scored> s = new ArrayList<>(data);
        s.sort(Comparator.comparingDouble(Scored::score));
        long pos = s.stream().filter(Scored::positive).count();
        long neg = s.size() - pos;
        if (pos == 0 || neg == 0) return Double.NaN;
        double rankSumPos = 0;
        int i = 0;
        while (i < s.size()) {
            int j = i;
            while (j + 1 < s.size() && s.get(j + 1).score() == s.get(i).score()) j++;
            double avgRank = (i + j) / 2.0 + 1; // postos 1-based, media nos empates
            for (int k = i; k <= j; k++) if (s.get(k).positive()) rankSumPos += avgRank;
            i = j + 1;
        }
        return (rankSumPos - pos * (pos + 1) / 2.0) / ((double) pos * neg);
    }

    /**
     * AUPRC como precisao media: soma, sobre os limiares distintos em ordem decrescente, de
     * (ganho de recall) x precisao no limiar (empates entram juntos). NaN se nao houver positivo.
     */
    public static double auprc(List<Scored> data) {
        List<Scored> s = new ArrayList<>(data);
        s.sort(Comparator.comparingDouble(Scored::score).reversed());
        long pos = s.stream().filter(Scored::positive).count();
        if (pos == 0) return Double.NaN;
        double ap = 0;
        int tp = 0;
        int seen = 0;
        int i = 0;
        while (i < s.size()) {
            int j = i;
            int tpBlock = 0;
            while (j < s.size() && s.get(j).score() == s.get(i).score()) {
                if (s.get(j).positive()) tpBlock++;
                j++;
            }
            tp += tpBlock;
            seen = j;
            ap += ((double) tpBlock / pos) * ((double) tp / seen);
            i = j;
        }
        return ap;
    }

    /** Fracao dos casos em que o causal ficou na posicao <= k (posicoes 1-based). */
    public static double recallAtK(List<Integer> causalRanks, int k) {
        if (causalRanks.isEmpty()) return Double.NaN;
        return causalRanks.stream().filter(r -> r <= k).count() / (double) causalRanks.size();
    }
}
