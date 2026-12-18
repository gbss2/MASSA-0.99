package massa.llm.tools;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import massa.prioritize.hpo.HpoOntology;

/**
 * Busca lexical local de termos HPO: cada termo pontua pela fracao das palavras do nome ou de um sinonimo
 * (4 letras ou mais, minusculas, sem acentos) presentes no texto. Nada sai da maquina.
 */
public final class HpoSearchTool {
    /** Termo candidato com a pontuacao lexical. */
    public record Candidate(String id, String name, double score) {}

    private final HpoOntology ontology;

    public HpoSearchTool(HpoOntology ontology) {
        this.ontology = ontology;
    }

    public List<Candidate> candidates(String text, int max) {
        Set<String> words = words(text);
        List<Candidate> out = new ArrayList<>();
        for (HpoOntology.Term t : ontology.terms()) {
            if (t.obsolete() || t.name() == null) continue;
            double best = score(t.name(), words);
            for (String s : t.synonyms()) best = Math.max(best, score(s, words));
            if (best > 0) out.add(new Candidate(t.id(), t.name(), best));
        }
        out.sort(Comparator.comparingDouble(Candidate::score).reversed().thenComparing(Candidate::id));
        return out.size() > max ? List.copyOf(out.subList(0, max)) : List.copyOf(out);
    }

    private static double score(String label, Set<String> textWords) {
        Set<String> lw = words(label);
        if (lw.isEmpty()) return 0;
        long hit = lw.stream().filter(textWords::contains).count();
        return (double) hit / lw.size();
    }

    static Set<String> words(String s) {
        String f = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        Set<String> out = new HashSet<>();
        for (String w : f.split("[^a-z0-9]+")) if (w.length() >= 4) out.add(w);
        return out;
    }
}
