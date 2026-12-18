package massa.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import massa.core.GenomeBuild;

/** Baixa bases do catalogo para um diretorio local e mantem manifest.json com a proveniencia. */
public final class DataManager {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path dataDir;
    private final DataCatalog catalog;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL) // nao segue https -> http
            .build();

    public DataManager(Path dataDir) {
        this(dataDir, DataCatalog.defaults());
    }

    public DataManager(Path dataDir, DataCatalog catalog) {
        this.dataDir = dataDir;
        this.catalog = catalog;
    }

    public Path manifestPath() { return dataDir.resolve("manifest.json"); }

    /** Baixa todos os arquivos da entrada; confere MD5 do arquivo principal quando houver. */
    public Path download(String name, GenomeBuild b) throws IOException, InterruptedException {
        return download(name, b, java.util.Set.of());
    }

    /** acceptedLicenses: valores de --accept-license; bases com licenca restrita exigem o seu. */
    public Path download(String name, GenomeBuild b, java.util.Set<String> acceptedLicenses)
            throws IOException, InterruptedException {
        var gate = DataCatalog.licenseGate(name);
        if (gate.isPresent() && !acceptedLicenses.contains(gate.get())) {
            throw new ManualDownloadException("A base '" + name + "' tem licenca restrita ("
                    + catalog.find(name, b).map(DataCatalog.Entry::license).orElse("?")
                    + "). Para continuar, confirme com --accept-license " + gate.get() + ".");
        }
        DataCatalog.Entry e = catalog.find(name, b)
                .orElseThrow(() -> new IllegalArgumentException("Base desconhecida: " + name + " (" + b.label() + ")"));
        if (e.manual()) throw new ManualDownloadException(e.helpOrNull().replace("<dir>", dataDir.toString()));
        Path dir = dataDir.resolve(name).resolve(b.label());
        Files.createDirectories(dir);
        List<String> files = new ArrayList<>();
        long bytes = 0;
        String expectedMd5 = e.checksumUrlOrNull() == null ? null : fetchMd5(e.checksumUrlOrNull());
        for (int i = 0; i < e.urls().size(); i++) {
            URI uri = checked(e.urls().get(i));
            Path target = dir.resolve(fileName(uri));
            Path part = dir.resolve(target.getFileName() + ".part");
            fetchToFile(uri, part);
            if (i == 0 && expectedMd5 != null) {
                String got = digest(part, "MD5");
                if (!got.equalsIgnoreCase(expectedMd5)) {
                    Files.deleteIfExists(part);
                    throw new IOException("MD5 nao confere para " + target.getFileName() + ": esperado "
                            + expectedMd5 + ", obtido " + got);
                }
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            files.add(target.getFileName().toString());
            bytes += Files.size(target);
        }
        Path main = dir.resolve(files.get(0));
        var spec = DataCatalog.tabix(name);
        if (spec.isPresent()) {
            Path tbi = TabixIndexer.ensureIndexed(main, spec.get());
            files.add(tbi.getFileName().toString());
            bytes = Files.size(main) + Files.size(tbi);
        }
        writeManifest(e, files, bytes, digest(main, "SHA-256"));
        return main;
    }

    /** Arquivo principal de uma base instalada. */
    public Path resolve(String name, GenomeBuild b) {
        Path dir = dataDir.resolve(name).resolve(b.label());
        Path main = catalog.find(name, b).filter(e -> !e.manual()).map(e -> dir.resolve(fileName(URI.create(e.urls().get(0))))).orElse(null);
        if (main == null || !Files.isRegularFile(main)) {
            // NotInstalledException faz o CLI sair com codigo 3 (antes: 1 com rastreio, visto em 'massa bench')
            throw new massa.source.SourceRegistry.NotInstalledException(
                    "Base '" + name + "' nao instalada. Execute: massa data download " + name, null);
        }
        return main;
    }

    /** Diretorio de uma base (para as que ocupam varios arquivos, como o gnomAD). */
    public Path dir(String name, GenomeBuild b) {
        Path dir = dataDir.resolve(name).resolve(b.label());
        if (!Files.isDirectory(dir)) {
            String help = catalog.find(name, b).map(DataCatalog.Entry::helpOrNull).orElse(null);
            throw new IllegalStateException("Base '" + name + "' nao instalada em " + dir
                    + (help != null ? ". " + help.replace("<dir>", dataDir.toString()) : ". Execute: massa data download " + name));
        }
        return dir;
    }

    /** A base so pode ser obtida a mao; a mensagem e a ajuda do catalogo. */
    public static final class ManualDownloadException extends IllegalStateException {
        public ManualDownloadException(String help) { super(help); }
    }

    /** Entradas do manifest.json (vazio se ainda nao existir). */
    public List<JsonNode> list() throws IOException {
        List<JsonNode> out = new ArrayList<>();
        if (!Files.exists(manifestPath())) return out;
        for (JsonNode n : MAPPER.readTree(manifestPath().toFile())) out.add(n);
        return out;
    }

    private static URI checked(String url) {
        URI u = URI.create(url);
        boolean local = "http".equals(u.getScheme()) && "127.0.0.1".equals(u.getHost());
        if (!"https".equals(u.getScheme()) && !local) throw new IllegalArgumentException("so https e aceito: " + url);
        return u;
    }

    private static String fileName(URI u) {
        String p = u.getPath();
        return p.substring(p.lastIndexOf('/') + 1);
    }

    private void fetchToFile(URI uri, Path part) throws IOException, InterruptedException {
        HttpResponse<Path> r = client.send(HttpRequest.newBuilder(uri).GET().build(),
                HttpResponse.BodyHandlers.ofFile(part));
        if (r.statusCode() != 200) {
            Files.deleteIfExists(part);
            throw new IOException("HTTP " + r.statusCode() + " ao baixar " + uri.getHost() + uri.getPath());
        }
    }

    private String fetchMd5(String url) throws IOException, InterruptedException {
        URI uri = checked(url);
        HttpResponse<String> r = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode() + " ao baixar " + uri.getPath());
        String md5 = r.body().trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (!md5.matches("[0-9a-f]{32}")) throw new IOException("arquivo MD5 invalido em " + uri.getPath());
        return md5;
    }

    static String digest(Path p, String algo) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance(algo);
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

    private synchronized void writeManifest(DataCatalog.Entry e, List<String> files, long bytes, String sha256)
            throws IOException {
        ArrayNode arr = MAPPER.createArrayNode();
        for (JsonNode n : list()) {
            if (!(n.path("name").asText().equals(e.name()) && n.path("build").asText().equals(e.build().label()))) {
                arr.add(n);
            }
        }
        ObjectNode o = arr.addObject();
        o.put("name", e.name());
        o.put("build", e.build().label());
        ArrayNode f = o.putArray("files");
        files.forEach(f::add);
        o.put("bytes", bytes);
        o.put("sha256", sha256);
        o.put("downloaded_at", Instant.now().toString());
        o.put("source_url", e.urls().get(0));
        o.put("license", e.license());
        Files.createDirectories(dataDir);
        Path tmp = dataDir.resolve("manifest.json.part");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), arr);
        Files.move(tmp, manifestPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
