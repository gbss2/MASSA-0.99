package massa.pipeline;

import java.util.Iterator;
import massa.store.VariantRow;

/** Fonte de variantes de entrada, lida em streaming. */
public interface VariantInput extends AutoCloseable {
    Iterator<VariantRow> iterator();

    String describe();

    @Override
    default void close() throws Exception {}
}
