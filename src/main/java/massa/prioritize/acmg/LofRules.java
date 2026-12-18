package massa.prioritize.acmg;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import massa.core.AnnotationValue;
import massa.prioritize.VariantView;

/**
 * PVS1 em arvore simplificada (roadmap R-14). So pontua (VERY_STRONG) quando a variante e de perda de
 * funcao no transcrito MANE, o gene tem validade ClinGen Definitive/Strong e haploinsuficiencia
 * (HI score 3). Os demais casos ficam como sugestao para a curadoria, com o motivo.
 */
public final class LofRules implements EvidenceRule {
    static final Set<String> LOF = Set.of("stop_gained", "frameshift_variant", "splice_acceptor_variant",
            "splice_donor_variant", "start_lost");
    private static final ObjectMapper JSON = new ObjectMapper();

    static boolean isLof(VariantView v) {
        AnnotationValue c = v.get("vep.consequence");
        if (c.status() != AnnotationValue.Status.PRESENT) return false;
        for (String t : c.value().split("[&,]")) if (LOF.contains(t.trim())) return true;
        return false;
    }

    /** true se o transcrito de referencia esta no ultimo exon ("n/N" com n == N). */
    static boolean lastExon(VariantView v) {
        AnnotationValue all = v.get("vep.all_transcripts_json");
        AnnotationValue tx = v.get("vep.transcript");
        if (all.status() != AnnotationValue.Status.PRESENT || tx.status() != AnnotationValue.Status.PRESENT) return false;
        try {
            for (JsonNode t : JSON.readTree(all.value())) {
                if (!t.path("transcript_id").asText().equals(tx.value())) continue;
                String[] e = t.path("exon").asText("").split("/");
                return e.length == 2 && e[0].trim().equals(e[1].trim());
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return false; // JSON ilegivel: nao afirma ultimo exon
        }
        return false;
    }

    @Override
    public List<Evidence> evaluate(VariantView v, List<Evidence> soFar) {
        if (!isLof(v)) return List.of();
        String validity = v.present("clingen.best_validity") ? v.get("clingen.best_validity").value() : null;
        String hi = v.present("clingen.hi_score") ? v.get("clingen.hi_score").value().trim() : null;
        String reason = null;
        if (validity == null) reason = "validade gene-doenca nao disponivel";
        else if (!validity.equals("Definitive") && !validity.equals("Strong")) reason = "validade gene-doenca " + validity;
        else if (!"3".equals(hi)) reason = "mecanismo de perda de funcao nao estabelecido";
        else if (v.get("vep.consequence").value().contains("start_lost")) reason = "avaliar codon de inicio alternativo";
        else if (!v.present("vep.mane_select")) reason = "transcrito de referencia nao e MANE";
        else if (lastExon(v)) reason = "ultimo exon: avaliar escape de NMD";
        if (reason != null) {
            return List.of(Evidence.suggested("PVS1", true, Strength.VERY_STRONG, "PVS1 requer curadoria: " + reason));
        }
        return List.of(Evidence.applied("PVS1", true, Strength.VERY_STRONG,
                v.get("vep.consequence").value() + " em " + v.get("vep.mane_select").value()
                        + "; ClinGen " + validity + ", HI 3", List.of("vep", "clingen")));
    }
}
