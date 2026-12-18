package massa.llm;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Unico conteudo que pode ir a um modelo externo: campos tipados de uma variante, sem texto clinico livre.
 * O {@link PayloadGuard} valida gene e termos HPO; aqui so a forma de cada campo e conferida.
 *
 * @param gene simbolo do gene (validado no HGNC pelo guarda)
 * @param hgvsc HGVS em transcrito, ou {@code null}
 * @param hgvsp HGVS em proteina, ou {@code null}
 * @param consequence termo de consequencia (Sequence Ontology), ou {@code null}
 * @param vkey chave canonica da unica variante do pedido
 * @param hpoIds termos HPO (validados na ontologia pelo guarda)
 * @param evidences codigos de evidencia com a justificativa gerada pelo MASSA
 * @param literatureSnippets trechos vindos do Europe PMC/PubMed
 */
public record ExternalPayload(String gene, String hgvsc, String hgvsp, String consequence, String vkey,
                              List<String> hpoIds, List<Evidence> evidences, List<String> literatureSnippets) {
    /** Evidencia calculada pelo MASSA. */
    public record Evidence(String code, String rationale) {}

    static final Pattern GENE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]{0,30}$");
    static final Pattern HGVSC = Pattern.compile("^([A-Za-z0-9_.]+:)?c\\.[A-Za-z0-9_+*>\\-]{1,80}$");
    static final Pattern HGVSP = Pattern.compile("^([A-Za-z0-9_.]+:)?p\\.[A-Za-z0-9_()=*?]{1,80}$");
    static final Pattern CONSEQUENCE = Pattern.compile("^[a-z0-9_&]{1,120}$");
    static final Pattern VKEY = Pattern.compile("^GRCh3[78]:[0-9XYMT]{1,2}:\\d{1,10}:[ACGTN]{1,200}:[ACGTN]{1,200}$");
    static final Pattern HPO = Pattern.compile("^HP:\\d{7}$");
    static final Pattern CODE = Pattern.compile("^[PB][A-Z]{1,3}\\d?(_[A-Za-z]{1,20})?$");
    static final int MAX_RATIONALE = 600;
    static final int MAX_SNIPPET = 4000;
    static final int MAX_SNIPPETS = 10;

    public ExternalPayload {
        require(gene != null && GENE.matcher(gene).matches(), "gene");
        require(hgvsc == null || HGVSC.matcher(hgvsc).matches(), "hgvsc");
        require(hgvsp == null || HGVSP.matcher(hgvsp).matches(), "hgvsp");
        require(consequence == null || CONSEQUENCE.matcher(consequence).matches(), "consequence");
        require(vkey != null && VKEY.matcher(vkey).matches(), "vkey");
        hpoIds = List.copyOf(hpoIds == null ? List.of() : hpoIds);
        evidences = List.copyOf(evidences == null ? List.of() : evidences);
        literatureSnippets = List.copyOf(literatureSnippets == null ? List.of() : literatureSnippets);
        for (String h : hpoIds) require(HPO.matcher(h).matches(), "hpoIds");
        for (Evidence e : evidences) {
            require(e != null && e.code() != null && CODE.matcher(e.code()).matches(), "evidences.code");
            require(e.rationale() == null || e.rationale().length() <= MAX_RATIONALE, "evidences.rationale");
        }
        require(literatureSnippets.size() <= MAX_SNIPPETS, "literatureSnippets");
        for (String s : literatureSnippets) require(s != null && s.length() <= MAX_SNIPPET, "literatureSnippets");
    }

    private static void require(boolean ok, String field) {
        if (!ok) throw new SecurityException("payload externo nao autorizado: campo " + field + " invalido");
    }
}
