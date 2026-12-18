package massa.source.dbsnp;

import static org.assertj.core.api.Assertions.assertThat;

import massa.core.GenomeBuild;
import massa.core.RsId;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;
import org.junit.jupiter.api.Test;

class RsResolverTest {
    private final FixtureFetcher f = new FixtureFetcher();
    private final RsResolver resolver = new RsResolver(f, new VariantNormalizer(null));

    @Test void rs429358() throws Exception {
        assertThat(resolver.resolve(RsId.parse("rs429358"), GenomeBuild.GRCH38).keys())
                .contains(VariantKey.parse("GRCh38:19:44908684:T:C"));
    }

    @Test void rs79776210() throws Exception {
        assertThat(resolver.resolve(RsId.parse("rs79776210"), GenomeBuild.GRCH38).keys())
                .contains(VariantKey.parse("GRCh38:1:230817770:G:A"));
    }

    @Test void indelNaoLanca() throws Exception {
        RsResolution r = resolver.resolve(RsId.parse("rs113993960"), GenomeBuild.GRCH38);
        assertThat(r.keys().size() + r.warnings().size()).isGreaterThanOrEqualTo(1);
    }

    @Test void fundidoSegueUmNivel() throws Exception {
        RsResolution r = resolver.resolve(RsId.parse("rs538831129"), GenomeBuild.GRCH38);
        assertThat(r.queried()).isEqualTo(RsId.parse("rs538831129"));
        // resposta real: rs538831129 foi fundido em rs11466445, uma repeticao GGC (delins) que so
        // vira chave com o genoma de referencia; sem ele, fica o aviso
        assertThat(r.current()).isEqualTo(RsId.parse("rs11466445"));
        assertThat(r.keys().size() + r.warnings().size()).isGreaterThanOrEqualTo(1);
        assertThat(f.calls).hasSize(2);
    }
}
