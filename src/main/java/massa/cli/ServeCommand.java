package massa.cli;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import massa.web.RunService;
import massa.web.WebServer;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** massa serve [--port 8765] [--work-dir massa-work]: interface web local (so 127.0.0.1, com token). */
@Command(name = "serve", description = "Interface web local (somente 127.0.0.1, com token)", mixinStandardHelpOptions = true)
public final class ServeCommand implements Callable<Integer> {
    @Option(names = "--port", defaultValue = "8765", description = "porta (padrao 8765)") int port;
    @Option(names = "--work-dir", defaultValue = "massa-work", description = "diretorio das execucoes") Path workDir;
    @Option(names = "--data-dir", defaultValue = "massa-data", description = "bases baixadas por 'massa data'") Path dataDir;
    @Option(names = "--fasta", description = "FASTA indexada do build (normalizacao de indels e visualizacao no genoma)") Path fasta;

    static String newToken() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    @Override
    public Integer call() throws Exception {
        String token = newToken();
        WebServer server = new WebServer(new RunService(workDir, dataDir, fasta, AnnotateCommand.registry), token);
        int p = server.start(port);
        System.out.println("MASSA em http://127.0.0.1:" + p + "/?token=" + token);
        System.err.println("Abra o endereco acima no navegador desta maquina. Ctrl+C encerra.");
        CountDownLatch stop = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.close();
            stop.countDown();
        }));
        stop.await();
        return Main.OK;
    }
}
