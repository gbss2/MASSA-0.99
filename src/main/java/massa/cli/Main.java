package massa.cli;

import java.io.InputStream;
import java.util.Properties;
import picocli.CommandLine;
import picocli.CommandLine.Command;

/** Ponto de entrada do MASSA. */
@Command(name = "massa", mixinStandardHelpOptions = true, versionProvider = Main.Version.class,
        description = "MASSA: anotacao de variantes", subcommands = {DataCommand.class, AnnotateCommand.class, BenchCommand.class, ValidateCommand.class, EnrichCommand.class, ServeAgentsCommand.class})
public final class Main implements Runnable {

    public static void main(String[] args) {
        System.exit(new CommandLine(new Main()).execute(args));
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
