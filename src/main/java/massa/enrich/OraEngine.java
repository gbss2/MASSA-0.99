package massa.enrich;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.commons.math3.distribution.HypergeometricDistribution;

/**
 * ORA hipergeometrico unilateral (R-17). So genes do universo contam; conjuntos com menos de minSize
 * ou mais de maxSize genes no universo sao excluidos; q-valor de Benjamini-Hochberg por colecao.
 */
public final class OraEngine {
    public static final String GENE_LENGTH_WARNING = "Aviso: listas derivadas de variantes favorecem genes longos,"
            + " que acumulam mais variantes; interprete o enriquecimento com cautela.";

    private final int minSize;
    private final int maxSize;

    public OraEngine(int minSize, int maxSize) {
        this.minSize = minSize;
        this.maxSize = maxSize;
    }

    public OraEngine() { this(5, 500); }

    public List<EnrichmentResult> run(Set<String> query, Set<String> universe, List<GeneSets.GeneSet> sets) {
        Set<String> q = new HashSet<>(query);
        q.retainAll(universe);
        int bigN = universe.size();
        int n = q.size();
        Map<String, List<EnrichmentResult>> byCollection = new LinkedHashMap<>();
        for (GeneSets.GeneSet s : sets) {
            Set<String> inU = new HashSet<>(s.genes());
            inU.retainAll(universe);
            int bigK = inU.size();
            if (bigK < minSize || bigK > maxSize) continue;
            Set<String> hits = new TreeSet<>(inU);
            hits.retainAll(q);
            int k = hits.size();
            double p = pValue(bigN, bigK, n, k);
            double ratio = n == 0 || bigK == 0 ? 0 : ((double) k / n) / ((double) bigK / bigN);
            byCollection.computeIfAbsent(s.collection(), x -> new ArrayList<>())
                    .add(new EnrichmentResult(s.collection(), s.id(), s.description(), k, bigK, n, bigN, ratio, p, 1.0,
                            new ArrayList<>(hits)));
        }
        List<EnrichmentResult> out = new ArrayList<>();
        for (List<EnrichmentResult> l : byCollection.values()) {
            double[] qs = benjaminiHochberg(l.stream().mapToDouble(EnrichmentResult::p).toArray());
            for (int i = 0; i < l.size(); i++) out.add(l.get(i).withQ(qs[i]));
        }
        out.sort(Comparator.comparingDouble(EnrichmentResult::p).thenComparing(EnrichmentResult::termId));
        return out;
    }

    /** P(X >= k) com X ~ Hipergeometrica(N, K, n). */
    static double pValue(int bigN, int bigK, int n, int k) {
        if (k <= 0 || bigN == 0) return 1.0;
        // upperCumulativeProbability(x) = P(X >= x)
        return new HypergeometricDistribution(null, bigN, bigK, n).upperCumulativeProbability(k);
    }

    /** q-valores de Benjamini-Hochberg na ordem de entrada. */
    public static double[] benjaminiHochberg(double[] p) {
        int m = p.length;
        Integer[] idx = new Integer[m];
        for (int i = 0; i < m; i++) idx[i] = i;
        java.util.Arrays.sort(idx, Comparator.comparingDouble(i -> p[i]));
        double[] q = new double[m];
        double min = 1.0;
        for (int r = m - 1; r >= 0; r--) {
            int i = idx[r];
            min = Math.min(min, p[i] * m / (r + 1));
            q[i] = Math.min(1.0, min);
        }
        return q;
    }
}
