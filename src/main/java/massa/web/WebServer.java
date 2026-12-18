package massa.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import io.javalin.Javalin;
import io.javalin.config.SizeUnit;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.ConflictResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.NotFoundResponse;
import io.javalin.http.UnauthorizedResponse;
import io.javalin.http.UploadedFile;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import massa.analysis.AnalysisRunner.InputType;
import massa.analysis.AnalysisRunner;
import massa.core.GenomeBuild;
import massa.store.MassaStore;

/**
 * Servidor local da interface (ADR-08): so 127.0.0.1, token em toda rota /api/*, Host e Origin conferidos
 * (protecao contra DNS rebinding), sem CORS. Os arquivos enviados recebem nomes fixos no diretorio da execucao.
 */
public final class WebServer implements AutoCloseable {
    public static final String HOST = "127.0.0.1";
    public static final String TOKEN_HEADER = "X-Massa-Token";
    public static final String TOKEN_COOKIE = "massa_token";
    static final long MAX_UPLOAD_GB = 2;

    private final RunService runs;
    private final String token;
    private final ObjectMapper om = new ObjectMapper();
    private Javalin app;
    private int port;

    private java.util.function.Supplier<massa.llm.LlmClient> llmFactory = () -> {
        try {
            return massa.llm.LlmConfig.from(massa.config.MassaConfig.load(null)).client(System::getenv);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    };
    private final Object auditLock = new Object();

    /** Troca a fabrica do modelo (testes). */
    void llmFactory(java.util.function.Supplier<massa.llm.LlmClient> f) { this.llmFactory = f; }

    public WebServer(RunService runs, String token) {
        if (token == null || !token.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("token deve ter 32 hexadecimais");
        this.runs = runs;
        this.token = token;
    }

    /** Sobe em 127.0.0.1:porta (0 = porta livre) e devolve a porta. */
    public int start(int requestedPort) {
        app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            cfg.jetty.defaultHost = HOST;
            cfg.http.maxRequestSize = MAX_UPLOAD_GB << 30;
            cfg.jetty.multipartConfig.maxFileSize(MAX_UPLOAD_GB, SizeUnit.GB);
            cfg.jetty.multipartConfig.maxTotalRequestSize(MAX_UPLOAD_GB, SizeUnit.GB);
            cfg.jetty.multipartConfig.maxInMemoryFileSize(1, SizeUnit.MB);
        });
        app.before(this::guard);
        routes(app);
        app.exception(IllegalArgumentException.class, (e, ctx) -> ctx.status(400).json(error(e.getMessage())));
        app.start(HOST, requestedPort);
        port = app.port();
        return port;
    }

    public int port() { return port; }

    RunService runs() { return runs; }

    private void routes(Javalin a) {
        a.get("/", this::index);
        a.get("/app.js", ctx -> asset(ctx, "app.js", "text/javascript; charset=utf-8"));
        a.get("/app.css", ctx -> asset(ctx, "app.css", "text/css; charset=utf-8"));
        a.get("/api/config", ctx -> ctx.json(WebConfig.defaults()));
        a.post("/api/runs/{id}/cancel", ctx -> {
            if (!runs.cancel(ctx.pathParam("id"))) throw new NotFoundResponse("execucao nao encontrada");
            ctx.json(runs.json(run(ctx)));
        });
        a.sse("/api/runs/{id}/events", client -> {
            RunService.Run r = runs.get(client.ctx().pathParam("id")).orElse(null);
            if (r == null) {
                client.sendEvent("done", "{\"status\":\"NOT_FOUND\"}");
                client.close();
                return;
            }
            client.keepAlive();
            Runnable unsubscribe = runs.subscribe(r, ev -> {
                String type = ev.path("type").asText();
                client.sendEvent(type, ev.toString());
                if (type.equals("done")) client.close();
            });
            client.onClose(unsubscribe);
            if (r.state() == RunService.State.QUEUED || r.state() == RunService.State.RUNNING) {
                client.sendEvent("progress", runs.event(r, "progress").toString());
            } else {
                unsubscribe.run();
                client.sendEvent("done", runs.event(r, "done").toString());
                client.close();
            }
        });
        a.post("/api/runs", this::submit);
        a.get("/api/runs", ctx -> {
            ArrayNode arr = om.createArrayNode();
            for (RunService.Run r : runs.list()) arr.add(runs.json(r));
            ctx.json(arr);
        });
        a.get("/api/runs/{id}", ctx -> ctx.json(runs.json(run(ctx))));
        a.delete("/api/runs/{id}", ctx -> {
            if (!runs.delete(ctx.pathParam("id"))) throw new NotFoundResponse("execucao nao encontrada");
            ctx.status(204);
        });
        a.get("/api/runs/{id}/variants", ctx -> {
            Map<String, String> q = new java.util.HashMap<>();
            ctx.queryParamMap().forEach((k, v) -> { if (!v.isEmpty()) q.put(k, v.get(0)); });
            VariantQuery.Params p = VariantQuery.Params.parse(q);
            withDb(run(ctx), (st, rid) -> ctx.json(new VariantQuery(st.connection(), rid).page(p)));
        });
        a.get("/api/runs/{id}/variants/{vkey}", ctx -> withDb(run(ctx), (st, rid) -> ctx.json(
                new VariantQuery(st.connection(), rid).detail(ctx.pathParam("vkey")).orElseThrow(() -> new NotFoundResponse("variante nao encontrada")))));
        a.post("/api/runs/{id}/variants/{vkey}/draft", this::draftAcmg);
        a.post("/api/runs/{id}/variants/{vkey}/draft/review", ctx -> {
            var body = new ObjectMapper().readTree(ctx.body());
            String action = body.path("action").asText("");
            if (!action.equals("approve") && !action.equals("reject")) throw new BadRequestResponse("action deve ser approve ou reject");
            String reviewer = body.path("reviewer").asText("");
            String edited = body.hasNonNull("edited_text") ? body.get("edited_text").asText() : null;
            withDb(run(ctx), (st, rid) -> {
                if (!massa.llm.LlmTables.review(st, rid, ctx.pathParam("vkey"), reviewer, action.equals("approve"), edited)) {
                    throw new NotFoundResponse("rascunho nao encontrado");
                }
                ctx.json(Map.of("status", action.equals("approve") ? massa.llm.LlmTables.REVIEWED : massa.llm.LlmTables.REJECTED));
            });
        });
        a.get("/api/runs/{id}/enrichment", ctx -> withDb(run(ctx), (st, rid) -> ctx.json(Exports.enrichment(st, rid))));
        a.get("/api/runs/{id}/export", ctx -> {
            String fmt = ctx.queryParam("format");
            if (fmt == null || !AnalysisRunner.FORMATS.contains(fmt)) {
                throw new BadRequestResponse("format deve ser um de " + String.join(", ", AnalysisRunner.FORMATS));
            }
            RunService.Run r = run(ctx);
            Path[] file = new Path[1];
            withDb(r, (st, rid) -> file[0] = AnalysisRunner.export(st, rid, List.of(fmt), r.dir().resolve("export")).get(0));
            ctx.header("Content-Disposition", "attachment; filename=\"massa-" + r.id() + "." + Exports.extension(fmt) + "\"");
            ctx.contentType(Exports.contentType(fmt));
            ctx.result(Files.newInputStream(file[0]));
        });
        a.get("/api/runs/{id}/track/{file}", ctx -> {
            RunService.Run r = run(ctx);
            String f = ctx.pathParam("file");
            if (!f.equals("massa.vcf.gz") && !f.equals("massa.vcf.gz.tbi")) throw new NotFoundResponse("arquivo desconhecido");
            Path dir = r.dir().resolve("track");
            synchronized (r) {
                if (!Files.isRegularFile(dir.resolve("massa.vcf.gz.tbi"))) {
                    withDb(r, (st, rid) -> AnalysisRunner.export(st, rid, List.of("vcf"), dir));
                }
            }
            seekable(ctx, dir.resolve(f), "application/octet-stream");
        });
        a.get("/api/reference/{file}", ctx -> {
            Path fasta = runs.fastaOrNull();
            if (fasta == null) throw new NotFoundResponse("servidor iniciado sem --fasta");
            Path target = switch (ctx.pathParam("file")) {
                case "genome.fa" -> fasta;
                case "genome.fa.fai" -> fasta.resolveSibling(fasta.getFileName() + ".fai");
                default -> throw new NotFoundResponse("arquivo desconhecido");
            };
            if (!Files.isRegularFile(target)) throw new NotFoundResponse("arquivo ausente");
            seekable(ctx, target, "text/plain");
        });
        a.get("/api/info", ctx -> ctx.json(Map.of("fasta", runs.fastaOrNull() != null,
                "igv", WebServer.class.getResource("/massa/web/vendor/igv.min.js") != null)));
        a.get("/vendor/igv.min.js", ctx -> asset(ctx, "vendor/igv.min.js", "text/javascript; charset=utf-8"));
        a.post("/api/hpo/curate", this::curateHpo);
        a.get("/api/sources", ctx -> {
            String asm = ctx.queryParam("assembly");
            ctx.json(runs.sources(asm == null || asm.isBlank() ? GenomeBuild.GRCH38 : GenomeBuild.parse(asm)));
        });
    }

    /** Host e Origin em toda requisicao; token nas rotas /api/*. */
    private void guard(Context ctx) {
        ctx.header("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; object-src 'none'; frame-ancestors 'none'");
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("Referrer-Policy", "no-referrer");
        String host = ctx.header("Host");
        if (!allowedAuthority(host)) throw new ForbiddenResponse("Host nao permitido");
        String origin = ctx.header("Origin");
        if (origin != null && !allowedOrigin(origin)) throw new ForbiddenResponse("Origin nao permitido");
        if (ctx.path().startsWith("/api/")) {
            String given = ctx.header(TOKEN_HEADER);
            if (given == null) given = ctx.cookie(TOKEN_COOKIE);
            if (!tokenOk(given)) throw new UnauthorizedResponse("token ausente ou invalido");
        }
    }

    boolean allowedAuthority(String host) {
        return host != null && (host.equals(HOST + ":" + port) || host.equals("localhost:" + port));
    }

    boolean allowedOrigin(String origin) {
        try {
            URI u = URI.create(origin);
            return "http".equals(u.getScheme()) && u.getPort() == port && u.getPath() != null && u.getPath().isEmpty()
                    && (HOST.equals(u.getHost()) || "localhost".equals(u.getHost()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean tokenOk(String given) {
        return given != null && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
    }

    /** /?token=... grava o cookie HttpOnly e redireciona para / (o token sai da barra de endereco). */
    private void index(Context ctx) throws IOException {
        String q = ctx.queryParam("token");
        if (q != null) {
            if (!tokenOk(q)) throw new UnauthorizedResponse("token invalido");
            ctx.header("Set-Cookie", TOKEN_COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict");
            ctx.redirect("/");
            return;
        }
        ctx.contentType("text/html; charset=utf-8");
        try (InputStream in = WebServer.class.getResourceAsStream("/massa/web/index.html")) {
            if (in == null) {
                ctx.result("<!DOCTYPE html><html><body><p>MASSA - somente para pesquisa; nao validado para uso diagnostico.</p></body></html>");
            } else {
                ctx.result(in.readAllBytes());
            }
        }
    }

    /** Arquivo com suporte a Range (206), para o igv.js ler pedacos da FASTA, do indice e do VCF. */
    private static final Pattern RANGE = Pattern.compile("^bytes=(\\d*)-(\\d*)$");

    /**
     * Atende um arquivo com suporte a um unico intervalo {@code Range: bytes=a-b}. O escritor seekable do
     * Javalin devolve o arquivo inteiro quando ele e menor que o bloco interno, e clientes como o igv.js
     * esperam exatamente o intervalo pedido, por isso o recorte e feito aqui.
     */
    static void seekable(Context ctx, Path file, String type) throws IOException {
        long size = Files.size(file);
        ctx.header("Accept-Ranges", "bytes");
        ctx.contentType(type);
        String header = ctx.header("Range");
        Matcher m = header == null ? null : RANGE.matcher(header.trim());
        if (m == null || !m.matches() || (m.group(1).isEmpty() && m.group(2).isEmpty())) {
            ctx.header("Content-Length", Long.toString(size));
            try (var in = Files.newInputStream(file)) {
                in.transferTo(ctx.outputStream());
            }
            return;
        }
        long from;
        long to;
        if (m.group(1).isEmpty()) {
            long suffix = Long.parseLong(m.group(2));
            from = Math.max(0, size - suffix);
            to = size - 1;
        } else {
            from = Long.parseLong(m.group(1));
            to = m.group(2).isEmpty() ? size - 1 : Math.min(Long.parseLong(m.group(2)), size - 1);
        }
        if (size == 0 || from >= size || from > to) {
            ctx.status(416).header("Content-Range", "bytes */" + size);
            return;
        }
        long len = to - from + 1;
        ctx.status(206).header("Content-Range", "bytes " + from + "-" + to + "/" + size);
        ctx.header("Content-Length", Long.toString(len));
        try (var ch = java.nio.channels.FileChannel.open(file);
             var out = java.nio.channels.Channels.newChannel(ctx.outputStream())) {
            long pos = from;
            long end = to + 1;
            while (pos < end) {
                long n = ch.transferTo(pos, end - pos, out);
                if (n <= 0) {
                    break;
                }
                pos += n;
            }
        }
    }

    private static void asset(Context ctx, String name, String type) throws IOException {
        try (InputStream in = WebServer.class.getResourceAsStream("/massa/web/" + name)) {
            if (in == null) throw new NotFoundResponse(name);
            ctx.contentType(type).result(in.readAllBytes());
        }
    }

    private void submit(Context ctx) throws IOException {
        UploadedFile input = ctx.uploadedFile("input");
        if (input == null) throw new BadRequestResponse("envie o arquivo no campo 'input'");
        String assembly = ctx.formParam("assembly");
        if (assembly == null || assembly.isBlank()) throw new BadRequestResponse("escolha o build (GRCh38 ou GRCh37)");
        GenomeBuild build = GenomeBuild.parse(assembly.trim());
        InputType type = inputType(ctx.formParam("input_type"));
        List<String> hpo = list(ctx.formParam("hpo"));
        for (String t : hpo) {
            if (!t.matches("HP:\\d{7}")) throw new BadRequestResponse("termo HPO invalido: " + t);
        }
        String src = ctx.formParam("sources");
        List<String> sources = src == null || src.isBlank() ? null : list(src);
        boolean online = "true".equalsIgnoreCase(ctx.formParam("allow_online")) || "on".equalsIgnoreCase(ctx.formParam("allow_online"));
        RunService.Run run;
        try {
            run = runs.reserve();
        } catch (RunService.BusyException e) {
            throw new ConflictResponse(e.getMessage());
        }
        try {
            Path in = save(input, run.inputDir(), type);
            Path bed = ctx.uploadedFile("bed") == null ? null : copy(ctx.uploadedFile("bed").content(), run.inputDir().resolve("regions.bed"));
            Path ped = ctx.uploadedFile("ped") == null ? null : copy(ctx.uploadedFile("ped").content(), run.inputDir().resolve("family.ped"));
            if (ped != null && type != InputType.VCF) throw new BadRequestResponse("PED so com VCF");
            String cfgJson = ctx.formParam("config");
            Path cfg = cfgJson == null || cfgJson.isBlank() ? null : WebConfig.writeYaml(cfgJson, run.dir().resolve("config.yaml"));
            runs.start(run, new RunService.Submission(type, build.label(), hpo, sources, online, displayName(input.filename()),
                    in, bed, ped, cfg));
        } catch (IOException | RuntimeException e) {
            runs.release(run);
            throw e;
        }
        ctx.status(201).json(runs.json(run));
    }

    /** Proposta de termos HPO a partir de texto clinico; so com modelo local e nada e gravado alem da auditoria. */
    private void curateHpo(Context ctx) throws Exception {
        var body = new ObjectMapper().readTree(ctx.body());
        String text = body.path("text").asText("");
        if (text.isBlank() || text.length() > 20_000) throw new BadRequestResponse("texto vazio ou com mais de 20000 caracteres");
        GenomeBuild build = GenomeBuild.parse(body.path("assembly").asText(""));
        Path obo = runs.dataDir().resolve("hpo").resolve(build.label()).resolve("hp.obo");
        if (!Files.isRegularFile(obo)) throw new ConflictResponse("ontologia HPO nao instalada para " + build.label());
        massa.llm.LlmClient client;
        try {
            client = llmFactory.get();
        } catch (massa.llm.LlmConfig.DisabledException e) {
            throw new ConflictResponse(e.getMessage());
        }
        if (!client.isLocal()) throw new ForbiddenResponse(massa.llm.agent.HpoCurationAgent.LOCAL_ONLY);
        var ontology = massa.prioritize.hpo.HpoOntology.read(obo);
        var guarded = new massa.llm.GuardedLlmClient(client, new massa.llm.PayloadGuard(g -> false, h -> false, List.of(), List.of()));
        massa.llm.agent.HpoCurationAgent.Result r;
        synchronized (auditLock) {
            try (MassaStore store = MassaStore.open(runs.workDir().resolve("llm-audit.duckdb"))) {
                r = new massa.llm.agent.HpoCurationAgent(guarded, new massa.llm.LlmAudit(store), ontology, 1024).propose(null, text);
            }
        }
        var om = new ObjectMapper();
        var out = om.createObjectNode();
        out.put("accepted", r.accepted());
        if (r.rejectReason() != null) out.put("reject_reason", r.rejectReason());
        out.put("discarded", r.discarded());
        for (var lst : List.of(Map.entry("terms", r.terms()), Map.entry("negated", r.negated()))) {
            ArrayNode arr = out.putArray(lst.getKey());
            for (var t : lst.getValue()) {
                arr.addObject().put("hpo_id", t.hpoId()).put("label", t.label()).put("evidence_span", t.evidenceSpan());
            }
        }
        ctx.json(out);
    }

    /** Gera o rascunho de justificativa ACMG de uma variante; modelo externo so com consultas online permitidas. */
    private void draftAcmg(Context ctx) throws Exception {
        RunService.Run r = run(ctx);
        String vkey = ctx.pathParam("vkey");
        massa.llm.LlmClient client;
        try {
            client = llmFactory.get();
        } catch (massa.llm.LlmConfig.DisabledException e) {
            throw new ConflictResponse(e.getMessage());
        }
        if (!client.isLocal() && !r.allowOnline()) {
            throw new ForbiddenResponse("modelo externo exige que a execucao permita consultas online");
        }
        withDb(r, (st, rid) -> {
            var input = massa.llm.LlmTables.draftInput(st, rid, vkey).orElseThrow(() -> new NotFoundResponse("variante sem classificacao"));
            massa.llm.PayloadGuard guard;
            if (client.isLocal()) {
                guard = new massa.llm.PayloadGuard(g -> false, h -> false, List.of(), List.of());
            } else {
                Path hgncFile = runs.dataDir().resolve("hgnc").resolve(r.assembly()).resolve("hgnc_complete_set.json");
                if (!Files.isRegularFile(hgncFile)) throw new ConflictResponse("HGNC nao instalado; necessario para modelo externo");
                guard = massa.llm.PayloadGuard.forRun(st, rid, massa.gene.HgncTable.load(hgncFile), null, pedIds(r),
                        List.of(r.displayName(), r.dir().toString(), r.inputDir().toString()));
            }
            var agent = new massa.llm.agent.AcmgDraftAgent(new massa.llm.GuardedLlmClient(client, guard), new massa.llm.LlmAudit(st), 1024);
            var res = agent.draft(input);
            if (res.accepted()) massa.llm.LlmTables.saveDraft(st, rid, vkey, res.json());
            var out = new ObjectMapper().createObjectNode();
            out.put("accepted", res.accepted());
            if (res.rejectReason() != null) out.put("reject_reason", res.rejectReason());
            if (res.accepted()) out.put("status", massa.llm.LlmTables.DRAFT);
            ctx.json(out);
        });
    }

    /** IDs de familia, individuo, pai e mae do PED da execucao, para o guarda de payload. */
    private static List<String> pedIds(RunService.Run r) throws IOException {
        Path ped = r.inputDir().resolve("family.ped");
        List<String> ids = new ArrayList<>();
        if (!Files.isRegularFile(ped)) return ids;
        for (String line : Files.readAllLines(ped, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.trim().split("\\s+");
            for (int i = 0; i < Math.min(4, c.length); i++) if (!c[i].equals("0")) ids.add(c[i]);
        }
        return ids;
    }

    private RunService.Run run(Context ctx) {
        return runs.get(ctx.pathParam("id")).orElseThrow(() -> new NotFoundResponse("execucao nao encontrada"));
    }

    interface DbWork { void run(MassaStore store, String dbRunId) throws Exception; }

    /**
     * DuckDB de uma execucao concluida. Um acesso por vez a cada execucao (o DuckDB nao aceita duas conexoes
     * de escrita ao mesmo arquivo), por isso a sincronizacao no objeto da execucao.
     */
    static void withDb(RunService.Run r, DbWork w) throws Exception {
        if (r.state() != RunService.State.DONE || r.dbRunId().isEmpty()) throw new ConflictResponse("execucao ainda nao concluida");
        synchronized (r) {
            try (MassaStore store = MassaStore.open(r.db())) {
                w.run(store, r.dbRunId().get());
            }
        }
    }

    static InputType inputType(String raw) {
        if (raw == null || raw.isBlank()) return InputType.VCF;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "vcf" -> InputType.VCF;
            case "tsv" -> InputType.TSV;
            case "rs" -> InputType.RS;
            default -> throw new BadRequestResponse("input_type deve ser vcf, tsv ou rs");
        };
    }

    /** Nome fixo pelo tipo e pelo conteudo (gzip/BGZF pelos bytes iniciais), nunca o nome enviado. */
    static Path save(UploadedFile f, Path dir, InputType type) throws IOException {
        try (BufferedInputStream in = new BufferedInputStream(f.content())) {
            in.mark(2);
            int b0 = in.read();
            int b1 = in.read();
            in.reset();
            boolean gz = b0 == 0x1f && b1 == 0x8b;
            String name = switch (type) {
                case VCF -> gz ? "input.vcf.gz" : "input.vcf";
                case TSV -> gz ? "input.tsv.gz" : "input.tsv";
                case RS -> "input.txt";
            };
            return copy(in, dir.resolve(name));
        }
    }

    private static Path copy(InputStream in, Path target) throws IOException {
        try (in) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    /** Nome do arquivo do cliente so para exibicao: sem diretorios, so caracteres comuns, ate 120. */
    static String displayName(String raw) {
        if (raw == null) return "";
        String base = raw.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ -]", "_");
        return base.length() > 120 ? base.substring(0, 120) : base;
    }

    private static List<String> list(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        for (String s : Arrays.asList(csv.split(","))) if (!s.isBlank()) out.add(s.trim());
        return out;
    }

    private java.util.Map<String, String> error(String msg) {
        return java.util.Map.of("error", msg == null ? "erro" : msg);
    }

    @Override
    public void close() {
        if (app != null) app.stop();
        runs.close();
    }
}
