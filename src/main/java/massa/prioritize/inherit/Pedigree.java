package massa.prioritize.inherit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Arquivo PED de 6 colunas: familia, individuo, pai, mae, sexo (1 M, 2 F, 0 desconhecido), fenotipo (2 afetado). */
public final class Pedigree {
    public enum Sex { MALE, FEMALE, UNKNOWN }

    public record Person(String family, String id, String father, String mother, Sex sex, boolean affected) {}

    /** Afetado com os dois genitores no pedigree. */
    public record Trio(Person child, Person father, Person mother) {
        public List<String> samples() { return List.of(child.id(), father.id(), mother.id()); }
    }

    private final Map<String, Person> people;

    Pedigree(List<Person> list) {
        Map<String, Person> m = new LinkedHashMap<>();
        for (Person p : list) {
            if (m.put(p.id(), p) != null) throw new IllegalArgumentException("individuo repetido no PED: " + p.id());
        }
        this.people = m;
    }

    public static Pedigree read(Path ped) throws IOException {
        List<Person> out = new ArrayList<>();
        int n = 0;
        for (String line : Files.readAllLines(ped, StandardCharsets.UTF_8)) {
            n++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.trim().split("\\s+");
            if (p.length < 6) throw new IOException("PED linha " + n + ": esperadas 6 colunas, encontradas " + p.length);
            Sex sex = switch (p[4]) {
                case "1" -> Sex.MALE;
                case "2" -> Sex.FEMALE;
                default -> Sex.UNKNOWN;
            };
            out.add(new Person(p[0], p[1], parent(p[2]), parent(p[3]), sex, p[5].equals("2")));
        }
        return new Pedigree(out);
    }

    private static String parent(String s) { return s.equals("0") || s.equals(".") ? null : s; }

    public List<Person> people() { return List.copyOf(people.values()); }

    /** O primeiro afetado com pai e mae presentes no PED. */
    public Optional<Trio> trio() {
        for (Person p : people.values()) {
            if (!p.affected() || p.father() == null || p.mother() == null) continue;
            Person f = people.get(p.father());
            Person m = people.get(p.mother());
            if (f != null && m != null) return Optional.of(new Trio(p, f, m));
        }
        return Optional.empty();
    }
}
