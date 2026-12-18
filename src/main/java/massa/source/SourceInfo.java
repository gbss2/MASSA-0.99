package massa.source;

import java.time.LocalDate;

/** Identificacao e proveniencia de uma fonte. */
public record SourceInfo(String name, String version, LocalDate date,
                         AccessMode mode, String license, String url) {}
