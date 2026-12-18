package massa.io;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import massa.core.GenomeBuild;
import massa.core.RsId;
import massa.core.VariantKey;
import massa.pipeline.VariantInput;
import massa.source.dbsnp.RsResolution;
import massa.source.dbsnp.RsResolver;
import massa.store.VariantRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Lista de rsIDs como entrada do pipeline: cada rsID e resolvido sob demanda em suas variantes. */
public final class RsVariantInput implements VariantInput {
    private static final Logger LOG = LoggerFactory.getLogger(RsVariantInput.class);

    private final Path file;
    private final List<RsId> ids;
    private final RsResolver resolver;
    private final GenomeBuild build;
    private int unresolved;

    public RsVariantInput(Path file, RsResolver resolver, GenomeBuild build) throws IOException {
        this.file = file;
        RsListReader.Result r = RsListReader.read(file);
        for (LineError e : r.errors()) LOG.warn("linha {} ignorada: {}", e.lineNumber(), e.message());
        this.ids = r.ids();
        this.resolver = resolver;
        this.build = build;
    }

    public int size() { return ids.size(); }

    /** rsIDs que nao renderam nenhuma variante (falha de rede, sem posicao no build, etc.). */
    public int unresolved() { return unresolved; }

    @Override public String describe() { return "lista de rsIDs " + file.getFileName(); }

    @Override
    public Iterator<VariantRow> iterator() {
        return new Iterator<>() {
            private int next = 0;
            private final Deque<VariantRow> buffer = new ArrayDeque<>();

            @Override public boolean hasNext() {
                while (buffer.isEmpty() && next < ids.size()) fill(ids.get(next++));
                return !buffer.isEmpty();
            }

            @Override public VariantRow next() {
                if (!hasNext()) throw new NoSuchElementException();
                return buffer.poll();
            }

            private void fill(RsId id) {
                try {
                    RsResolution r = resolver.resolve(id, build);
                    r.warnings().forEach(w -> LOG.warn("{}", w));
                    if (r.keys().isEmpty()) unresolved++;
                    for (VariantKey k : r.keys()) buffer.add(new VariantRow(k, id.toString(), null, null, null));
                } catch (IOException e) {
                    unresolved++;
                    LOG.warn("{} nao resolvido: {}", id, e.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrompido", e);
                }
            }
        };
    }
}
