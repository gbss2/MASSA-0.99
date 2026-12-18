package massa.enrich;

import java.util.List;

/** Um conjunto testado: k de n genes da lista estao entre os K do conjunto, num universo de N. */
public record EnrichmentResult(String collection, String termId, String description, int k, int bigK, int n, int bigN,
                               double ratio, double p, double q, List<String> genes) {
    public EnrichmentResult {
        genes = List.copyOf(genes);
    }

    public EnrichmentResult withQ(double newQ) {
        return new EnrichmentResult(collection, termId, description, k, bigK, n, bigN, ratio, p, newQ, genes);
    }
}
