package massa.io;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import massa.core.RsId;

/** Le uma lista de rsIDs, uma por linha, sem abortar em linha ruim. */
public final class RsListReader {
    private RsListReader() {}

    public record Result(List<RsId> ids, List<LineError> errors) {}

    public static Result read(Path p) throws IOException {
        Set<RsId> ids = new LinkedHashSet<>();
        List<LineError> errors = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            String line;
            int n = 0;
            while ((line = r.readLine()) != null) {
                n++;
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                try {
                    ids.add(RsId.parse(t));
                } catch (IllegalArgumentException e) {
                    errors.add(new LineError(n, line, e.getMessage()));
                }
            }
        }
        return new Result(List.copyOf(ids), List.copyOf(errors));
    }
}
