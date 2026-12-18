package massa.data;

import htsjdk.samtools.util.BlockCompressedInputStream;
import htsjdk.samtools.util.BlockCompressedOutputStream;
import htsjdk.tribble.SimpleFeature;
import htsjdk.tribble.index.Index;
import htsjdk.tribble.index.tabix.TabixFormat;
import htsjdk.tribble.index.tabix.TabixIndexCreator;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPInputStream;

/** Garante que um TSV comprimido esteja em BGZF e tenha indice tabix (.tbi) ao lado. */
public final class TabixIndexer {
    /** Colunas 1-based como no tabix; a posicao final e a mesma da inicial (variantes de 1 base de inicio). */
    public record Spec(int seqCol, int posCol, char meta, int skipLines) {}

    private TabixIndexer() {}

    public static Path tbi(Path gz) { return gz.resolveSibling(gz.getFileName() + ".tbi"); }

    /** Recomprime para BGZF se for gzip comum e (re)cria o .tbi. Devolve o caminho do .tbi. */
    public static Path ensureIndexed(Path gz, Spec spec) throws IOException {
        if (!isBgzf(gz)) recompress(gz);
        Path tbi = tbi(gz);
        if (Files.isRegularFile(tbi) && Files.getLastModifiedTime(tbi).compareTo(Files.getLastModifiedTime(gz)) >= 0) return tbi;
        TabixFormat fmt = new TabixFormat(TabixFormat.GENERIC_FLAGS, spec.seqCol(), spec.posCol(), spec.posCol(),
                spec.meta(), spec.skipLines());
        TabixIndexCreator creator = new TabixIndexCreator(fmt);
        try (BlockCompressedInputStream in = new BlockCompressedInputStream(gz)) {
            int lineNo = 0;
            long ptr = in.getFilePointer();
            String line;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (lineNo > spec.skipLines() && !line.isEmpty() && line.charAt(0) != spec.meta()) {
                    String[] f = line.split("\t", Math.max(spec.seqCol(), spec.posCol()) + 1);
                    int pos;
                    try {
                        pos = Integer.parseInt(f[spec.posCol() - 1].trim());
                    } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                        throw new IOException("linha " + lineNo + " de " + gz.getFileName() + " sem posicao na coluna " + spec.posCol(), e);
                    }
                    creator.addFeature(new SimpleFeature(f[spec.seqCol() - 1], pos, pos), ptr);
                }
                ptr = in.getFilePointer();
            }
            Index idx = creator.finalizeIndex(ptr);
            Path part = tbi.resolveSibling(tbi.getFileName() + ".part");
            idx.write(part);
            Files.move(part, tbi, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IllegalArgumentException e) {
            throw new IOException("nao deu para indexar " + gz.getFileName() + " (arquivo precisa estar ordenado): " + e.getMessage(), e);
        }
        return tbi;
    }

    static boolean isBgzf(Path p) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(p))) {
            return BlockCompressedInputStream.isValidFile(in);
        }
    }

    private static void recompress(Path gz) throws IOException {
        Path part = gz.resolveSibling(gz.getFileName() + ".bgzf.part");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(gz), 1 << 16), StandardCharsets.UTF_8));
             OutputStream out = new BlockCompressedOutputStream(part.toFile())) {
            String line;
            while ((line = r.readLine()) != null) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
                out.write('\n');
            }
        }
        Files.move(part, gz, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
