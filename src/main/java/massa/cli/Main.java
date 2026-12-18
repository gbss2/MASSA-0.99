package massa.cli;

import java.io.InputStream;
import java.util.Properties;
import picocli.CommandLine;
import picocli.CommandLine.Command;

/** Ponto de entrada do MASSA. */
@Command(name = "massa", mixinStandardHelpOptions = true, versionProvider = Main.Version.class,
        description = "MASSA: anotacao de variantes", subcommands = {DataCommand.class, AnnotateCommand.class, ExportCommand.class, RunsCommand.class, ServeCommand.class, BenchCommand.class,
                ValidateCommand.class, EnrichCommand.class, ServeAgentsCommand.class, QcCommand.class,
                massa.llm.eval.EvalCommand.class})
public final class Main implements Runnable {

    public static final String BANNER_SUFFIX = " - somente para pesquisa; nao validado para uso diagnostico.";

    /** Codigos de saida estaveis. */
    public static final int OK = 0, UNEXPECTED = 1, USAGE = 2, NOT_INSTALLED = 3, SOURCE_ERRORS = 4;

    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    /** Linha de comando com o aviso de pesquisa e o mapeamento de excecoes para codigos de saida. */
    public static CommandLine commandLine() {
        CommandLine cl = new CommandLine(new Main());
        CommandLine.IExecutionStrategy last = new CommandLine.RunLast();
        cl.setExecutionStrategy(parse -> {
            System.err.println("MASSA " + version() + BANNER_SUFFIX);
            return last.execute(parse);
        });
        cl.setParameterExceptionHandler((ex, a) -> {
            System.err.println("MASSA " + version() + BANNER_SUFFIX);
            System.err.println(ex.getMessage());
            return USAGE;
        });
        cl.setExecutionExceptionHandler((ex, c, parse) -> {
            System.err.println("erro: " + ex.getMessage());
            if (ex instanceof massa.source.SourceRegistry.NotInstalledException
                    || ex instanceof massa.data.DataManager.ManualDownloadException) return NOT_INSTALLED;
            if (ex instanceof IllegalArgumentException || ex instanceof java.nio.file.NoSuchFileException
                    || ex instanceof massa.llm.LlmConfig.DisabledException) return USAGE;
            org.slf4j.LoggerFactory.getLogger(Main.class).error("erro inesperado", ex);
            return UNEXPECTED;
        });
        return cl;
    }

    @Override
    public void run() {
        new CommandLine(this).usage(System.out);
    }

    /** Versao lida do pom.properties que o Maven grava no JAR. */
    public static String version() {
        try (InputStream in = Main.class.getResourceAsStream("/META-INF/maven/massa/massa/pom.properties")) {
            if (in == null) return "desconhecida";
            Properties p = new Properties();
            p.load(in);
            return p.getProperty("version", "desconhecida");
        } catch (java.io.IOException e) {
            return "desconhecida";
        }
    }

    static final class Version implements CommandLine.IVersionProvider {
        @Override public String[] getVersion() { return new String[] {"massa " + version()}; }
    }
}
