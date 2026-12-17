package massa.io.out;

/** Codifica texto para um valor de INFO do VCF: sem espaco, ';', '=', ',' nem quebra de linha. */
public final class InfoEncoding {
    private InfoEncoding() {}

    public static String encode(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '%' -> b.append("%25");
                case ';' -> b.append("%3B");
                case '=' -> b.append("%3D");
                case ',' -> b.append("%2C");
                case ' ', '\n', '\r', '\t' -> b.append('_');
                default -> b.append(c);
            }
        }
        return b.toString();
    }

    /** Inverso de encode para os escapes %; '_' continua '_' (espaco nao e recuperavel). */
    public static String decode(String s) {
        return s.replace("%3B", ";").replace("%3D", "=").replace("%2C", ",").replace("%25", "%");
    }
}
