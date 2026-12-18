package massa.prioritize.hpo;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ontologia HPO lida de hp.obo (so as estrofes [Term]; so relacoes is_a). */
public final class HpoOntology {
    public record Term(String id, String name, List<String> isA, List<String> altIds, boolean obsolete, List<String> synonyms) {
        public Term {
            isA = List.copyOf(isA);
            altIds = List.copyOf(altIds);
            synonyms = List.copyOf(synonyms);
        }

        public Term(String id, String name, List<String> isA, List<String> altIds, boolean obsolete) {
            this(id, name, isA, altIds, obsolete, List.of());
        }
    }

    private final Map<String, Term> terms;
    private final Map<String, String> altToPrimary;
    private final Map<String, Set<String>> ancestorCache = new HashMap<>();

    HpoOntology(Collection<Term> list) {
        Map<String, Term> t = new HashMap<>();
        Map<String, String> alt = new HashMap<>();
        for (Term x : list) {
            t.put(x.id(), x);
            for (String a : x.altIds()) alt.put(a, x.id());
        }
        this.terms = Map.copyOf(t);
        this.altToPrimary = Map.copyOf(alt);
    }

    public static HpoOntology read(Path obo) throws IOException {
        try (BufferedReader r = Files.newBufferedReader(obo, StandardCharsets.UTF_8)) {
            return parse(r);
        }
    }

    static HpoOntology parse(BufferedReader r) throws IOException {
        List<Term> out = new ArrayList<>();
        String line;
        boolean inTerm = false;
        String id = null;
        String name = null;
        List<String> isA = new ArrayList<>();
        List<String> alt = new ArrayList<>();
        List<String> syn = new ArrayList<>();
        boolean obsolete = false;
        while (true) {
            line = r.readLine();
            boolean stanza = line == null || line.startsWith("[");
            if (stanza) {
                if (inTerm && id != null) out.add(new Term(id, name, isA, alt, obsolete, syn));
                if (line == null) break;
                inTerm = line.trim().equals("[Term]");
                id = null;
                name = null;
                isA = new ArrayList<>();
                alt = new ArrayList<>();
                syn = new ArrayList<>();
                obsolete = false;
                continue;
            }
            if (!inTerm) continue;
            int c = line.indexOf(": ");
            if (c < 0) continue;
            String key = line.substring(0, c);
            String val = line.substring(c + 2).trim();
            switch (key) {
                case "id" -> id = val;
                case "name" -> name = val;
                case "is_a" -> isA.add(val.split("\\s+!", 2)[0].trim());
                case "alt_id" -> alt.add(val);
                case "is_obsolete" -> obsolete = val.equals("true");
                case "synonym" -> {
                    int a = val.indexOf('"');
                    int b = val.indexOf('"', a + 1);
                    if (a >= 0 && b > a) syn.add(val.substring(a + 1, b));
                }
                default -> { /* outros campos nao sao usados */ }
            }
        }
        return new HpoOntology(out);
    }

    public int size() { return terms.size(); }

    /** Todos os termos, inclusive obsoletos. */
    public Collection<Term> terms() { return terms.values(); }

    public Term term(String id) { return terms.get(id); }

    /** Id primario de um termo (aceita alt_id). Termo inexistente ou obsoleto e erro. */
    public String resolve(String id) {
        String key = id.trim();
        String primary = terms.containsKey(key) ? key : altToPrimary.get(key);
        if (primary == null) throw new IllegalArgumentException("termo HPO inexistente: " + key);
        if (terms.get(primary).obsolete()) throw new IllegalArgumentException("termo HPO obsoleto: " + key);
        return primary;
    }

    /** Ancestrais por is_a, incluindo o proprio termo. Ids desconhecidos voltam so com o proprio. */
    public Set<String> ancestors(String id) {
        Set<String> cached = ancestorCache.get(id);
        if (cached != null) return cached;
        Set<String> seen = new LinkedHashSet<>();
        Deque<String> todo = new ArrayDeque<>(List.of(id));
        while (!todo.isEmpty()) {
            String x = todo.pop();
            if (!seen.add(x)) continue;
            Term t = terms.get(x);
            if (t != null) todo.addAll(t.isA());
        }
        Set<String> result = Set.copyOf(seen);
        ancestorCache.put(id, result);
        return result;
    }
}
