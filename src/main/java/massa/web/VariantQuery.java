package massa.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Consultas da tabela de variantes e do painel de detalhe. Paginacao no DuckDB (LIMIT/OFFSET); ordenacao so por
 * uma lista fixa de colunas; todo filtro vai como parametro vinculado, nunca concatenado.
 */
public final class VariantQuery {
    public static final int MAX_SIZE = 500;
    /** Nome aceito em ?sort= -> expressao SQL fixa. */
    static final Map<String, List<String>> SORTS = Map.of(
            "rank", List.of("r.rank"),
            "score", List.of("r.score"),
            "chrom_pos", List.of("CASE WHEN regexp_matches(v.chrom, '^[0-9]+$') THEN lpad(v.chrom, 2, '0') ELSE v.chrom END", "v.pos"),
            "gene", List.of("a.gene_v"),
            "af", List.of("TRY_CAST(a.af_v AS DOUBLE)"),
            "points", List.of("c.points"));

    /** Campo da tabela -> campos de anotacao (o primeiro PRESENT vence). */
    static final Map<String, List<String>> COLUMNS = new LinkedHashMap<>();
    static {
        COLUMNS.put("gene", List.of("vep.gene", "clinvar.gene"));
        COLUMNS.put("consequence", List.of("vep.most_severe"));
        COLUMNS.put("af", List.of("gnomad.af"));
        COLUMNS.put("clinvar", List.of("clinvar.clnsig"));
        COLUMNS.put("stars", List.of("clinvar.stars"));
    }

    public record Params(int page, int size, String sort, boolean desc, String geneOrNull, Double minScoreOrNull,
                         String labelOrNull, Boolean passedOrNull) {
        public Params {
            if (page < 1) throw new IllegalArgumentException("page deve ser >= 1");
            if (size < 1 || size > MAX_SIZE) throw new IllegalArgumentException("size deve estar entre 1 e " + MAX_SIZE);
            if (!SORTS.containsKey(sort)) throw new IllegalArgumentException("sort invalido: use " + String.join(", ", SORTS.keySet()));
        }

        /** Le os parametros da URL; valores invalidos -> IllegalArgumentException (400). */
        public static Params parse(Map<String, String> q) {
            String dir = q.getOrDefault("dir", "asc").toLowerCase(Locale.ROOT);
            if (!dir.equals("asc") && !dir.equals("desc")) throw new IllegalArgumentException("dir deve ser asc ou desc");
            String passed = blank(q.get("passed"));
            if (passed != null && !passed.equals("true") && !passed.equals("false")) {
                throw new IllegalArgumentException("passed deve ser true ou false");
            }
            String minScore = blank(q.get("min_score"));
            return new Params(intParam(q.get("page"), 1), intParam(q.get("size"), 50), q.getOrDefault("sort", "rank"),
                    dir.equals("desc"), blank(q.get("gene")), minScore == null ? null : number(minScore), blank(q.get("class")),
                    passed == null ? null : Boolean.valueOf(passed));
        }

        private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

        private static int intParam(String s, int dflt) {
            if (s == null || s.isBlank()) return dflt;
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("numero invalido: " + s);
            }
        }

        private static double number(String s) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("min_score invalido: " + s);
            }
        }
    }

    private final Connection conn;
    private final String runId;
    private final ObjectMapper om = new ObjectMapper();

    public VariantQuery(Connection conn, String runId) {
        this.conn = conn;
        this.runId = runId;
    }

    private static String pivot() {
        StringBuilder b = new StringBuilder("SELECT vkey");
        for (Map.Entry<String, List<String>> e : COLUMNS.entrySet()) {
            String c = e.getKey();
            // primeiro campo PRESENT na ordem da lista; senao o estado do primeiro campo encontrado
            StringBuilder v = new StringBuilder("COALESCE(");
            StringBuilder s = new StringBuilder("COALESCE(");
            for (int i = 0; i < e.getValue().size(); i++) {
                String f = e.getValue().get(i).replace("'", "");
                v.append(i == 0 ? "" : ", ").append("max(CASE WHEN field = '").append(f).append("' AND status = 'PRESENT' THEN value END)");
                s.append(i == 0 ? "" : ", ").append("max(CASE WHEN field = '").append(f).append("' AND status = 'PRESENT' THEN 'PRESENT' END)");
            }
            for (String f : e.getValue()) s.append(", max(CASE WHEN field = '").append(f.replace("'", "")).append("' THEN status END)");
            b.append(", ").append(v).append(") AS ").append(c).append("_v, ").append(s).append(") AS ").append(c).append("_s");
        }
        List<String> fields = new ArrayList<>();
        COLUMNS.values().forEach(l -> l.forEach(f -> fields.add("'" + f.replace("'", "") + "'")));
        b.append(" FROM annotation WHERE run_id = ? AND field IN (").append(String.join(", ", fields)).append(") GROUP BY vkey");
        return b.toString();
    }

    private static final String FROM = " FROM variant v"
            + " LEFT JOIN ranking r ON r.run_id = v.run_id AND r.vkey = v.vkey"
            + " LEFT JOIN classification c ON c.run_id = v.run_id AND c.vkey = v.vkey"
            + " LEFT JOIN filter_result f ON f.run_id = v.run_id AND f.vkey = v.vkey"
            + " LEFT JOIN a ON a.vkey = v.vkey";

    private record Where(String sql, List<Object> args) {}

    private Where where(Params p) {
        StringBuilder w = new StringBuilder(" WHERE v.run_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(runId);
        if (p.geneOrNull() != null) {
            w.append(" AND upper(a.gene_v) = upper(?)");
            args.add(p.geneOrNull());
        }
        if (p.minScoreOrNull() != null) {
            w.append(" AND r.score >= ?");
            args.add(p.minScoreOrNull());
        }
        if (p.labelOrNull() != null) {
            w.append(" AND c.label = ?");
            args.add(p.labelOrNull());
        }
        if (p.passedOrNull() != null) {
            w.append(" AND COALESCE(f.passed, true) = ?");
            args.add(p.passedOrNull());
        }
        return new Where(w.toString(), args);
    }

    public ObjectNode page(Params p) throws SQLException {
        Where w = where(p);
        String with = "WITH a AS (" + pivot() + ")";
        long total;
        try (PreparedStatement ps = conn.prepareStatement(with + " SELECT count(*)" + FROM + w.sql())) {
            int i = bind(ps, 1, List.of(runId));
            bind(ps, i, w.args());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                total = rs.getLong(1);
            }
        }
        String order = orderBy(p);
        String sql = with + " SELECT v.vkey, r.rank, r.score, c.points, c.label, f.passed, a.*, a.gene_v AS gene" + FROM + w.sql()
                + " ORDER BY " + order + ", v.vkey LIMIT ? OFFSET ?";
        ObjectNode out = om.createObjectNode();
        out.put("total", total);
        out.put("page", p.page());
        out.put("size", p.size());
        ArrayNode rows = out.putArray("rows");
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = bind(ps, 1, List.of(runId));
            i = bind(ps, i, w.args());
            ps.setInt(i++, p.size());
            ps.setLong(i, (long) (p.page() - 1) * p.size());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ObjectNode r = rows.addObject();
                    r.put("vkey", rs.getString("vkey"));
                    putNullable(r, "rank", (Integer) rs.getObject("rank"));
                    Object score = rs.getObject("score");
                    if (score == null) r.putNull("score"); else r.put("score", ((Number) score).doubleValue());
                    for (String c : COLUMNS.keySet()) r.set(c, cell(rs.getString(c + "_s"), rs.getString(c + "_v")));
                    putNullable(r, "points", (Integer) rs.getObject("points"));
                    String label = rs.getString("label");
                    if (label == null) r.putNull("label"); else r.put("label", label);
                    Object passed = rs.getObject("passed");
                    if (passed == null) r.putNull("passed"); else r.put("passed", (Boolean) passed);
                }
            }
        }
        return out;
    }

    private static String orderBy(Params p) {
        String dir = p.desc() ? " DESC NULLS LAST" : " ASC NULLS LAST";
        List<String> parts = new ArrayList<>();
        for (String expr : SORTS.get(p.sort())) parts.add(expr + dir);
        return String.join(", ", parts);
    }

    /** PRESENT vira o valor; os outros estados viram {"status": ...}; sem linha = NOT_QUERIED. */
    private JsonNode cell(String status, String value) {
        if ("PRESENT".equals(status)) return om.getNodeFactory().textNode(value);
        ObjectNode o = om.createObjectNode();
        o.put("status", status == null ? "NOT_QUERIED" : status);
        return o;
    }

    private static void putNullable(ObjectNode o, String k, Integer v) {
        if (v == null) o.putNull(k); else o.put(k, v);
    }

    private static int bind(PreparedStatement ps, int start, List<Object> args) throws SQLException {
        int i = start;
        for (Object a : args) {
            if (a instanceof Boolean b) ps.setBoolean(i++, b);
            else if (a instanceof Double d) ps.setDouble(i++, d);
            else ps.setString(i++, a.toString());
        }
        return i;
    }

    /** Painel de detalhe; vazio se a variante nao existe na execucao. */
    public Optional<ObjectNode> detail(String vkey) throws SQLException {
        ObjectNode out = om.createObjectNode();
        String build;
        try (PreparedStatement ps = conn.prepareStatement("SELECT v.chrom, v.pos, v.ref, v.alt, v.input_id, v.filter, v.qual,"
                + " r.genome_build FROM variant v JOIN run r ON r.run_id = v.run_id WHERE v.run_id = ? AND v.vkey = ?")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                out.put("vkey", vkey);
                out.put("chrom", rs.getString(1));
                out.put("pos", rs.getInt(2));
                out.put("ref", rs.getString(3));
                out.put("alt", rs.getString(4));
                if (rs.getString(5) != null) out.put("input_id", rs.getString(5));
                if (rs.getString(6) != null) out.put("filter", rs.getString(6));
                build = rs.getString(8);
                out.put("assembly", build);
            }
        }
        Map<String, String> versions = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT source_name, source_version FROM run_source WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) versions.put(rs.getString(1), rs.getString(2));
            }
        }
        ObjectNode sources = out.putObject("annotations");
        String transcripts = null;
        String alleleId = null;
        try (PreparedStatement ps = conn.prepareStatement("SELECT source_name, field, status, value FROM annotation"
                + " WHERE run_id = ? AND vkey = ? ORDER BY source_name, field")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String src = rs.getString(1);
                    ObjectNode s = (ObjectNode) sources.get(src);
                    if (s == null) {
                        s = sources.putObject(src);
                        s.put("version", versions.getOrDefault(src, ""));
                        s.putObject("fields");
                    }
                    String field = rs.getString(2);
                    ((ObjectNode) s.get("fields")).set(field, cell(rs.getString(3), rs.getString(4)));
                    if ("PRESENT".equals(rs.getString(3))) {
                        if (field.equals("vep.all_transcripts_json")) transcripts = rs.getString(4);
                        if (field.equals("clinvar.allele_id")) alleleId = rs.getString(4);
                    }
                }
            }
        }
        ArrayNode ev = out.putArray("evidence");
        try (PreparedStatement ps = conn.prepareStatement("SELECT code, pathogenic, strength, state, points, rationale, source_ids"
                + " FROM evidence WHERE run_id = ? AND vkey = ? ORDER BY code")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ObjectNode e = ev.addObject();
                    e.put("code", rs.getString(1));
                    e.put("pathogenic", rs.getBoolean(2));
                    e.put("strength", rs.getString(3));
                    e.put("state", rs.getString(4));
                    e.put("points", rs.getInt(5));
                    e.put("rationale", rs.getString(6));
                    ArrayNode ids = e.putArray("source_ids");
                    String raw = rs.getString(7);
                    if (raw != null) for (String id : raw.split(",")) if (!id.isBlank()) ids.add(id.trim());
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT points, label, disclaimer FROM classification WHERE run_id = ? AND vkey = ?")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ObjectNode c = out.putObject("classification");
                    c.put("points", rs.getInt(1));
                    c.put("label", rs.getString(2));
                    c.put("disclaimer", rs.getString(3));
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT rank, score, components_json, missing_json FROM ranking WHERE run_id = ? AND vkey = ?")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ObjectNode r = out.putObject("ranking");
                    r.put("rank", rs.getInt(1));
                    Object score = rs.getObject(2);
                    if (score == null) r.putNull("score"); else r.put("score", ((Number) score).doubleValue());
                    r.set("components", parse(rs.getString(3)));
                    r.set("missing", parse(rs.getString(4)));
                    r.put("explain", explain(r));
                }
            }
        }
        out.set("transcripts", transcripts == null ? om.createArrayNode() : parse(transcripts));
        ArrayNode gts = out.putArray("genotypes");
        try (PreparedStatement ps = conn.prepareStatement("SELECT sample, gt, dp, gq FROM genotype WHERE run_id = ? AND vkey = ? ORDER BY sample")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ObjectNode g = gts.addObject();
                    g.put("sample", rs.getString(1));
                    g.put("gt", rs.getString(2));
                    putNullable(g, "dp", (Integer) rs.getObject(3));
                    putNullable(g, "gq", (Integer) rs.getObject(4));
                }
            }
        }
        ArrayNode lit = out.putArray("literature");
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT claim, pmids, verified, status FROM llm_literature WHERE run_id = ? AND vkey = ? ORDER BY claim")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ObjectNode c = lit.addObject();
                    c.put("claim", rs.getString(1));
                    ArrayNode pm = c.putArray("pmids");
                    for (String p : rs.getString(2).split(",")) {
                        if (p.matches("\\d{1,9}")) pm.add(p);
                    }
                    c.put("verified", rs.getBoolean(3));
                    c.put("status", rs.getString(4));
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT json, status, reviewer, edited_text FROM llm_draft WHERE run_id = ? AND vkey = ?")) {
            ps.setString(1, runId);
            ps.setString(2, vkey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ObjectNode d = out.putObject("draft");
                    d.set("content", parse(rs.getString(1)));
                    d.put("status", rs.getString(2));
                    if (rs.getString(3) != null) d.put("reviewer", rs.getString(3));
                    if (rs.getString(4) != null) d.put("edited_text", rs.getString(4));
                }
            }
        }
        out.set("links", links(out, alleleId, build));
        return Optional.of(out);
    }

    /** Links montados no servidor, so com valores ja conferidos (numeros, bases, cromossomo). */
    ObjectNode links(ObjectNode v, String alleleIdOrNull, String build) {
        ObjectNode l = om.createObjectNode();
        String chrom = v.get("chrom").asText();
        int pos = v.get("pos").asInt();
        String ref = v.get("ref").asText();
        String alt = v.get("alt").asText();
        boolean grch37 = "GRCh37".equals(build);
        if (alleleIdOrNull != null && alleleIdOrNull.matches("\\d+")) {
            l.put("clinvar", "https://www.ncbi.nlm.nih.gov/clinvar/?term=" + alleleIdOrNull + "%5Balleleid%5D");
        }
        if (chrom.matches("[0-9XYM]{1,2}|MT") && ref.matches("[ACGTN]+") && alt.matches("[ACGTN]+")) {
            l.put("gnomad", "https://gnomad.broadinstitute.org/variant/" + chrom + "-" + pos + "-" + ref + "-" + alt
                    + "?dataset=" + (grch37 ? "gnomad_r2_1" : "gnomad_r4"));
            l.put("ensembl", "https://" + (grch37 ? "grch37" : "www") + ".ensembl.org/Homo_sapiens/Location/View?r="
                    + URLEncoder.encode(chrom + ":" + pos + "-" + pos, StandardCharsets.UTF_8));
        }
        JsonNode id = v.get("input_id");
        if (id != null && id.asText().matches("rs\\d+")) l.put("dbsnp", "https://www.ncbi.nlm.nih.gov/snp/" + id.asText());
        return l;
    }

    private static String explain(ObjectNode r) {
        if (r.get("score").isNull()) return "rank " + r.get("rank").asInt() + "; sem score (todos os componentes ausentes)";
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "rank %d; score %.2f =", r.get("rank").asInt(), r.get("score").asDouble()));
        int i = 0;
        for (JsonNode c : r.path("components")) {
            b.append(i++ == 0 ? " " : " + ").append(String.format(Locale.ROOT, "%s %.2f", c.path("name").asText(), c.path("contribution").asDouble()));
        }
        List<String> missing = new ArrayList<>();
        r.path("missing").forEach(m -> missing.add(m.asText()));
        if (!missing.isEmpty()) b.append(" (").append(String.join(", ", missing)).append(" ausente)");
        return b.toString();
    }

    private JsonNode parse(String json) {
        if (json == null || json.isBlank()) return om.createArrayNode();
        try {
            return om.readTree(json);
        } catch (JsonProcessingException e) {
            return om.getNodeFactory().textNode(json);
        }
    }
}
