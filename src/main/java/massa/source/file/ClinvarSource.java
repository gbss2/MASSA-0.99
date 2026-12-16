package massa.source.file;

import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFHeaderLine;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import massa.core.AnnotationValue;
import massa.core.GenomeBuild;
import massa.core.VariantNormalizer;
import massa.source.AccessMode;
import massa.source.SourceInfo;

/** ClinVar a partir do VCF oficial do NCBI (bgzip + tabix). */
public final class ClinvarSource extends TabixVcfSource {
    public static final List<String> FIELDS = List.of(
            "clinvar.clnsig", "clinvar.revstat", "clinvar.stars",
            "clinvar.condition", "clinvar.allele_id", "clinvar.gene");

    private final SourceInfo info;

    public ClinvarSource(Path vcfGz, GenomeBuild build, VariantNormalizer n) {
        super(vcfGz, build, n);
        String fileDate = null;
        for (VCFHeaderLine l : reader.getFileHeader().getMetaDataInInputOrder()) {
            if (l.getKey().equals("fileDate")) fileDate = l.getValue();
        }
        String version = fileDate == null ? "desconhecida" : fileDate;
        this.info = new SourceInfo("clinvar", version, parseDate(fileDate), AccessMode.FILE,
                "Public domain (NCBI)", "https://ftp.ncbi.nlm.nih.gov/pub/clinvar/");
    }

    private static LocalDate parseDate(String s) {
        if (s == null) return null;
        for (DateTimeFormatter f : List.of(DateTimeFormatter.BASIC_ISO_DATE, DateTimeFormatter.ISO_LOCAL_DATE)) {
            try {
                return LocalDate.parse(s, f);
            } catch (DateTimeParseException e) {
                // tenta o proximo formato
            }
        }
        return null;
    }

    @Override public SourceInfo info() { return info; }

    @Override public List<String> fields() { return FIELDS; }

    /** Estrelas do ClinVar a partir de CLNREVSTAT. */
    static int stars(String revstat) {
        if (revstat == null) return 0;
        return switch (revstat) {
            case "practice_guideline" -> 4;
            case "reviewed_by_expert_panel" -> 3;
            case "criteria_provided,_multiple_submitters,_no_conflicts" -> 2;
            case "criteria_provided,_single_submitter", "criteria_provided,_conflicting_classifications" -> 1;
            default -> 0;
        };
    }

    @Override
    protected Map<String, AnnotationValue> extract(VariantContext vc, int altIndex) {
        Map<String, AnnotationValue> m = new LinkedHashMap<>();
        AnnotationValue rev = info(vc, "CLNREVSTAT");
        m.put("clinvar.clnsig", info(vc, "CLNSIG"));
        m.put("clinvar.revstat", rev);
        m.put("clinvar.stars", rev.status() == AnnotationValue.Status.PRESENT
                ? AnnotationValue.present(Integer.toString(stars(rev.value()))) : AnnotationValue.absent());
        m.put("clinvar.condition", info(vc, "CLNDN"));
        m.put("clinvar.allele_id", info(vc, "ALLELEID"));
        m.put("clinvar.gene", info(vc, "GENEINFO"));
        return m;
    }
}
