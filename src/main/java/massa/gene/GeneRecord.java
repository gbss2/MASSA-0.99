package massa.gene;

import java.util.List;

/** Uma linha do HGNC complete set (so os campos que o MASSA usa). Ids ausentes ficam null. */
public record GeneRecord(String hgncId, String symbol, String name, String locusGroup, String locusType,
                         List<String> aliasSymbols, List<String> prevSymbols, String ensemblGeneId, String entrezId,
                         List<String> omimIds, List<String> maneSelect) {
    public GeneRecord {
        aliasSymbols = List.copyOf(aliasSymbols);
        prevSymbols = List.copyOf(prevSymbols);
        omimIds = List.copyOf(omimIds);
        maneSelect = List.copyOf(maneSelect);
    }

    public boolean proteinCoding() { return "protein-coding gene".equals(locusGroup); }
}
