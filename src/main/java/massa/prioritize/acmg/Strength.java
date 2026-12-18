package massa.prioritize.acmg;

/** Forca de uma evidencia em pontos (Tavtigian et al. 2020). */
public enum Strength {
    SUPPORTING(1), MODERATE(2), STRONG(4), VERY_STRONG(8), STANDALONE(8);

    private final int points;

    Strength(int points) { this.points = points; }

    public int points() { return points; }
}
