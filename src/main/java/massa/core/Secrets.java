package massa.core;

public final class Secrets {
    private Secrets() {}
    public static String require(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank())
            throw new IllegalStateException("Variavel de ambiente ausente: " + name);
        return v;
    }
    public static String optional(String name, String defaultValue) {
        String v = System.getenv(name);
        return (v == null || v.isBlank()) ? defaultValue : v;
    }
}
