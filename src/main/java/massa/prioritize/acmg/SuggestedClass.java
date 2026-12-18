package massa.prioritize.acmg;

/** Classe sugerida; sempre acompanhada do aviso de que requer curadoria. */
public record SuggestedClass(int points, String label, boolean standaloneBenign) {
    public static final String DISCLAIMER = "sugestao automatica - requer curadoria";
}
