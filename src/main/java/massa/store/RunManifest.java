package massa.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Proveniencia de uma execucao: versao do MASSA, build, entrada e versao/data de cada fonte (F-27). */
public record RunManifest(String runId, String massaVersion, String genomeBuild, String inputPath,
                          String inputSha256, Timestamp startedAt, Timestamp finishedAt, String status,
                          List<Source> sources) {

    public record Source(String name, String version, LocalDate date, String accessMode, String license) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static RunManifest load(MassaStore s, String runId) throws SQLException {
        var c = s.connection();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT massa_version, genome_build, input_path, input_sha256, started_at, finished_at, status"
                        + " FROM run WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("execucao inexistente: " + runId);
                List<Source> sources = new ArrayList<>();
                try (PreparedStatement q = c.prepareStatement(
                        "SELECT source_name, source_version, source_date, access_mode, license"
                                + " FROM run_source WHERE run_id = ? ORDER BY source_name")) {
                    q.setString(1, runId);
                    try (ResultSet r = q.executeQuery()) {
                        while (r.next()) {
                            java.sql.Date d = r.getDate(3);
                            sources.add(new Source(r.getString(1), r.getString(2),
                                    d == null ? null : d.toLocalDate(), r.getString(4), r.getString(5)));
                        }
                    }
                }
                return new RunManifest(runId, rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5), rs.getTimestamp(6), rs.getString(7), List.copyOf(sources));
            }
        }
    }

    public String toJson() {
        ObjectNode o = MAPPER.createObjectNode();
        o.put("run_id", runId);
        o.put("massa_version", massaVersion);
        o.put("genome_build", genomeBuild);
        o.put("input_path", inputPath);
        o.put("input_sha256", inputSha256);
        o.put("started_at", startedAt == null ? null : startedAt.toInstant().toString());
        o.put("finished_at", finishedAt == null ? null : finishedAt.toInstant().toString());
        o.put("status", status);
        ArrayNode arr = o.putArray("sources");
        for (Source s : sources) {
            ObjectNode n = arr.addObject();
            n.put("name", s.name());
            n.put("version", s.version());
            n.put("date", s.date() == null ? null : s.date().toString());
            n.put("access_mode", s.accessMode());
            n.put("license", s.license());
        }
        return o.toString();
    }

    /** Linhas de cabecalho (ex.: prefixo "##" para VCF, "#" para TSV). */
    public List<String> toHeaderLines(String prefix) {
        List<String> out = new ArrayList<>();
        out.add(prefix + "MASSA_version=" + massaVersion);
        out.add(prefix + "MASSA_build=" + genomeBuild);
        out.add(prefix + "MASSA_run=" + runId);
        for (Source s : sources) {
            out.add(prefix + "MASSA_source=" + s.name() + "|" + s.version() + "|"
                    + (s.date() == null ? "." : s.date()) + "|" + s.accessMode() + "|"
                    + (s.license() == null ? "." : s.license()));
        }
        return out;
    }

    public static String sha256(Path p) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
