package massa.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import massa.gene.HgncTable;
import massa.prioritize.hpo.HpoOntology;
import massa.store.MassaStore;

/**
 * Garante por codigo que nenhum dado identificavel de paciente vai a um modelo externo. Nao ha opcao para
 * desliga-lo. Pedidos externos so podem ser criados por {@link #externalRequest}; o texto final ainda e
 * conferido contra IDs de amostra, nome e caminho do arquivo de entrada, CPF, e-mail e datas.
 */
public final class PayloadGuard {
    static final String NOT_AUTHORIZED = "payload externo nao autorizado";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern CPF = Pattern.compile("\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern DATE = Pattern.compile("\\d{2}/\\d{2}/\\d{4}");
    private static final Pattern ANY_VKEY = Pattern.compile("GRCh3[78]:[0-9XYMT]{1,2}:\\d+:[ACGTN]+:[ACGTN]+");

    private final Predicate<String> knownGene;
    private final Predicate<String> knownHpo;
    private final List<Pattern> sampleIds = new ArrayList<>();
    private final List<String> inputNames = new ArrayList<>();
    private final Set<LlmRequest> issued = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    /**
     * @param knownGene simbolo aceito como gene
     * @param knownHpo termo HPO existente e nao obsoleto
     * @param sampleIds IDs de amostra da execucao e do PED
     * @param inputNames nomes e caminhos do arquivo de entrada
     */
    public PayloadGuard(Predicate<String> knownGene, Predicate<String> knownHpo,
                        Collection<String> sampleIds, Collection<String> inputNames) {
        this.knownGene = knownGene;
        this.knownHpo = knownHpo;
        for (String id : sampleIds) {
            if (id != null && !id.isBlank()) {
                this.sampleIds.add(Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(id.trim()) + "(?![A-Za-z0-9])"));
            }
        }
        for (String n : inputNames) {
            if (n != null && !n.isBlank()) {
                this.inputNames.add(n.toLowerCase(Locale.ROOT));
                String file = Path.of(n).getFileName() == null ? n : Path.of(n).getFileName().toString();
                this.inputNames.add(file.toLowerCase(Locale.ROOT));
            }
        }
    }

    /** Guarda de uma execucao: amostras da tabela genotype mais as do PED, e o nome/caminho da entrada. */
    public static PayloadGuard forRun(MassaStore store, String runId, HgncTable hgnc, HpoOntology hpoOrNull,
                                      Collection<String> pedIds, Collection<String> inputNames) throws SQLException {
        Set<String> samples = new LinkedHashSet<>(pedIds);
        try (var ps = store.connection().prepareStatement("SELECT DISTINCT sample FROM genotype WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) samples.add(rs.getString(1));
            }
        }
        Predicate<String> gene = s -> hgnc.bySymbol(s).gene().isPresent();
        Predicate<String> hpo = id -> {
            if (hpoOrNull == null) return false;
            HpoOntology.Term t = hpoOrNull.term(id);
            return t != null && !t.obsolete();
        };
        return new PayloadGuard(gene, hpo, samples, inputNames);
    }

    /** Monta o pedido externo a partir de um payload tipado; e o unico jeito de criar um. */
    public LlmRequest externalRequest(ExternalPayload p, String system, String jsonSchemaOrNull, int maxTokens) {
        if (!knownGene.test(p.gene())) throw new SecurityException(NOT_AUTHORIZED + ": gene fora do HGNC");
        for (String h : p.hpoIds()) {
            if (!knownHpo.test(h)) throw new SecurityException(NOT_AUTHORIZED + ": termo HPO desconhecido");
        }
        String user;
        try {
            user = JSON.writeValueAsString(p);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("payload nao serializavel", e);
        }
        LlmRequest r = new LlmRequest(system, user, jsonSchemaOrNull, maxTokens);
        checkText(r.fullText());
        issued.add(r);
        return r;
    }

    /** Confere o texto que vai sair; lanca {@link SecurityException} com o tipo do dado encontrado. */
    public void checkText(String text) {
        for (Pattern id : sampleIds) {
            if (id.matcher(text).find()) throw new SecurityException(NOT_AUTHORIZED + ": contem ID de amostra");
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String n : inputNames) {
            if (lower.contains(n)) throw new SecurityException(NOT_AUTHORIZED + ": contem nome ou caminho do arquivo de entrada");
        }
        if (CPF.matcher(text).find()) throw new SecurityException(NOT_AUTHORIZED + ": contem CPF");
        if (EMAIL.matcher(text).find()) throw new SecurityException(NOT_AUTHORIZED + ": contem e-mail");
        if (DATE.matcher(text).find()) throw new SecurityException(NOT_AUTHORIZED + ": contem data");
        Set<String> keys = new LinkedHashSet<>();
        Matcher m = ANY_VKEY.matcher(text);
        while (m.find()) keys.add(m.group());
        if (keys.size() > 1) throw new SecurityException(NOT_AUTHORIZED + ": mais de uma variante no pedido");
    }

    /** Consome um pedido emitido por este guarda; devolve {@code false} se ele nao foi criado aqui. */
    boolean consume(LlmRequest r) {
        return issued.remove(r);
    }
}
