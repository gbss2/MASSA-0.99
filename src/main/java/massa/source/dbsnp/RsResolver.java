package massa.source.dbsnp;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import massa.core.GenomeBuild;
import massa.core.RsId;
import massa.core.VariantNormalizer;
import massa.source.HttpFetcher;

/** Resolve um rsID em variantes pelo NCBI Variation Services, seguindo uma fusao no maximo. */
public final class RsResolver {
    static final String BASE = "https://api.ncbi.nlm.nih.gov/variation/v0/refsnp/";

    private final HttpFetcher fetcher;
    private final VariantNormalizer normalizer;

    public RsResolver(HttpFetcher fetcher, VariantNormalizer normalizer) {
        this.fetcher = fetcher;
        this.normalizer = normalizer;
    }

    public RsResolution resolve(RsId id, GenomeBuild b) throws IOException, InterruptedException {
        RsResolution first = fetch(id, b);
        if (!first.merged()) return first;
        RsResolution cur = fetch(first.current(), b);
        List<String> w = new ArrayList<>(first.warnings());
        w.addAll(cur.warnings());
        if (cur.merged()) w.add(first.current() + " tambem fundido em " + cur.current() + "; nao seguido");
        return new RsResolution(id, cur.queried(), cur.merged() ? List.of() : cur.keys(), w);
    }

    private RsResolution fetch(RsId id, GenomeBuild b) throws IOException, InterruptedException {
        return RefSnpParser.parse(fetcher.get(URI.create(BASE + id.id())), b, normalizer);
    }
}
