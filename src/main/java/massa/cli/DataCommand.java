package massa.cli;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import massa.core.GenomeBuild;
import massa.data.DataManager;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** massa data download|list */
@Command(name = "data", description = "Gerencia as bases locais",
        subcommands = {DataCommand.Download.class, DataCommand.ListCmd.class}, mixinStandardHelpOptions = true)
public final class DataCommand {

    @Command(name = "download", description = "Baixa uma base (ex.: clinvar)", mixinStandardHelpOptions = true)
    static final class Download implements Callable<Integer> {
        @Parameters(index = "0", description = "nome da base") String name;
        @Option(names = "--assembly", defaultValue = "GRCh38") String assembly;
        @Option(names = "--dir", defaultValue = "massa-data") Path dir;
        @Option(names = "--accept-license", split = ",", description = "licencas aceitas (ex.: cadd-noncommercial)")
        java.util.Set<String> accepted = new java.util.HashSet<>();

        @Override public Integer call() throws Exception {
            Path p;
            try {
                p = new DataManager(dir).download(name, GenomeBuild.parse(assembly), accepted);
            } catch (DataManager.ManualDownloadException e) {
                System.out.println(e.getMessage());
                return 3;
            }
            System.out.println("Instalado: " + p);
            return 0;
        }
    }

    @Command(name = "list", description = "Lista as bases instaladas", mixinStandardHelpOptions = true)
    static final class ListCmd implements Callable<Integer> {
        @Option(names = "--dir", defaultValue = "massa-data") Path dir;

        @Override public Integer call() throws Exception {
            List<JsonNode> entries = new DataManager(dir).list();
            System.out.printf("%-12s %-8s %14s  %-24s %s%n", "nome", "build", "bytes", "baixado_em", "licenca");
            for (JsonNode n : entries) {
                System.out.printf("%-12s %-8s %14d  %-24s %s%n", n.path("name").asText(), n.path("build").asText(),
                        n.path("bytes").asLong(), n.path("downloaded_at").asText(), n.path("license").asText());
            }
            return 0;
        }
    }
}
