package massa.source.dbsnp;

import static org.assertj.core.api.Assertions.assertThat;

import massa.core.GenomeBuild;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import org.junit.jupiter.api.Test;

class RefSnpParserTest {
    private final VariantNormalizer n = new VariantNormalizer(null);

    @Test void snvGrch38() throws Exception {
        RsResolution r = RefSnpParser.parse(FixtureFetcher.read("429358"), GenomeBuild.GRCH38, n);
        assertThat(r.keys()).containsExactly(VariantKey.parse("GRCh38:19:44908684:T:C"));
        assertThat(r.merged()).isFalse();
    }

    @Test void escolheOBuildPedido() throws Exception {
        RsResolution r = RefSnpParser.parse(FixtureFetcher.read("429358"), GenomeBuild.GRCH37, n);
        assertThat(r.keys()).containsExactly(VariantKey.parse("GRCh37:19:45411941:T:C"));
    }

    @Test void indelSemReferenciaViraAviso() throws Exception {
        RsResolution r = RefSnpParser.parse(FixtureFetcher.read("113993960"), GenomeBuild.GRCH38, n);
        assertThat(r.keys().size() + r.warnings().size()).isGreaterThanOrEqualTo(1);
    }

    @Test void fundido() throws Exception {
        RsResolution r = RefSnpParser.parse(FixtureFetcher.read("538831129"), GenomeBuild.GRCH38, n);
        assertThat(r.merged()).isTrue();
        assertThat(r.keys()).isEmpty();
        assertThat(r.warnings()).anyMatch(w -> w.contains("fundido"));
    }

    @Test void semPosicaoNoBuild() throws Exception {
        RsResolution r = RefSnpParser.parse(FixtureFetcher.read("79776210"), GenomeBuild.GRCH37, n);
        assertThat(r.keys()).isEmpty();
        assertThat(r.warnings()).isNotEmpty();
    }
}
