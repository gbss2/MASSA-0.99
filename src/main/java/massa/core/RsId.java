package massa.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Identificador dbSNP; long para nao estourar int (F-16). */
public record RsId(long id) {
    private static final Pattern RS = Pattern.compile("(?i)^rs([1-9][0-9]{0,11})$");

    public RsId {
        if (id <= 0) throw new IllegalArgumentException("rsID deve ser positivo: " + id);
    }

    public static RsId parse(String s) {
        if (s == null) throw new IllegalArgumentException("rsID ausente");
        Matcher m = RS.matcher(s.trim());
        if (!m.matches()) throw new IllegalArgumentException("rsID invalido: " + s);
        return new RsId(Long.parseLong(m.group(1)));
    }

    @Override
    public String toString() { return "rs" + id; }
}
