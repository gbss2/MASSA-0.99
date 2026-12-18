package massa.validate;

import java.util.ArrayList;
import java.util.List;

/**
 * Casos sinteticos: cada variante causal e inserida sozinha num fundo de variantes e recebe a posicao
 * que teria no ranking (score desc; empate conta contra o causal, para nao inflar o resultado).
 */
public final class SpikeIn {
    private SpikeIn() {}

    /** Posicao 1-based de cada causal entre o fundo; score nulo vai para o fim. */
    public static List<Integer> ranks(List<Double> background, List<Double> causal) {
        List<Integer> out = new ArrayList<>();
        for (Double c : causal) {
            double cs = c == null ? Double.NEGATIVE_INFINITY : c;
            int ahead = 0;
            for (Double b : background) {
                double bs = b == null ? Double.NEGATIVE_INFINITY : b;
                if (bs >= cs) ahead++;
            }
            out.add(ahead + 1);
        }
        return out;
    }
}
