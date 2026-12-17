package massa.io;

import java.util.Iterator;
import java.util.NoSuchElementException;
import massa.pipeline.VariantInput;
import massa.store.VariantRow;

/** Repassa so as variantes que sobrepoem alguma regiao do BED e conta as descartadas. */
public final class RegionFilterInput implements VariantInput {
    private final VariantInput in;
    private final BedRegions regions;
    private long discarded;

    public RegionFilterInput(VariantInput in, BedRegions regions) {
        this.in = in;
        this.regions = regions;
    }

    public long discarded() { return discarded; }

    @Override public String describe() { return in.describe() + " filtrado por BED"; }

    @Override
    public Iterator<VariantRow> iterator() {
        Iterator<VariantRow> it = in.iterator();
        return new Iterator<>() {
            private VariantRow next;

            @Override public boolean hasNext() {
                while (next == null && it.hasNext()) {
                    VariantRow r = it.next();
                    if (regions.overlaps(r.key())) next = r;
                    else discarded++;
                }
                return next != null;
            }

            @Override public VariantRow next() {
                if (!hasNext()) throw new NoSuchElementException();
                VariantRow r = next;
                next = null;
                return r;
            }
        };
    }

    @Override
    public void close() throws Exception {
        in.close();
    }
}
