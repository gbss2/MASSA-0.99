package massa.source.dbsnp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import massa.core.GenomeBuild;
import massa.core.NeedsReferenceException;
import massa.core.RsId;
import massa.core.Spdi;
import massa.core.VariantKey;
import massa.core.VariantNormalizer;

/** Le o JSON do endpoint refsnp do NCBI Variation Services (substitui o parser XML, F-02/F-05). */
public final class RefSnpParser {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RefSnpParser() {}

    public static RsResolution parse(String json, GenomeBuild build, VariantNormalizer n) throws IOException {
        JsonNode root = MAPPER.readTree(json);
        RsId queried = RsId.parse("rs" + root.path("refsnp_id").asText());
        List<String> warnings = new ArrayList<>();

        JsonNode mergedInto = root.path("merged_snapshot_data").path("merged_into");
        if (mergedInto.isArray() && mergedInto.size() > 0) {
            RsId current = RsId.parse("rs" + mergedInto.get(0).asText());
            warnings.add(queried + " fundido em " + current);
            return new RsResolution(queried, current, List.of(), warnings);
        }

        Set<VariantKey> keys = new LinkedHashSet<>();
        boolean placed = false;
        for (JsonNode pl : root.path("primary_snapshot_data").path("placements_with_allele")) {
            if (!pl.path("seq_id").asText().startsWith("NC_") || !onBuild(pl, build)) continue;
            placed = true;
            for (JsonNode a : pl.path("alleles")) {
                JsonNode s = a.path("allele").path("spdi");
                String del = s.path("deleted_sequence").asText();
                String ins = s.path("inserted_sequence").asText();
                if (del.equals(ins)) continue; // alelo de referencia
                Spdi spdi = new Spdi(s.path("seq_id").asText(), s.path("position").asInt(), del, ins);
                try {
                    keys.add(n.fromSpdi(build, spdi));
                } catch (NeedsReferenceException e) {
                    warnings.add(queried + ": " + spdi + " exige genoma de referencia; variante omitida");
                } catch (IllegalArgumentException e) {
                    warnings.add(queried + ": " + spdi + " ignorado: " + e.getMessage());
                }
            }
        }
        if (!placed) warnings.add(queried + ": sem posicao em " + build.label());
        return new RsResolution(queried, queried, new ArrayList<>(keys), warnings);
    }

    private static boolean onBuild(JsonNode placement, GenomeBuild build) {
        for (JsonNode t : placement.path("placement_annot").path("seq_id_traits_by_assembly")) {
            if (t.path("assembly_name").asText().startsWith(build.label())) return true;
        }
        return false;
    }
}
