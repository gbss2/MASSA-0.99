package massa.store;

/** Genotipo de uma amostra do pedigree para um ALT (GT reescrito em relacao ao ALT dividido). */
public record SampleCall(String sample, String gt, Integer dp, Integer gq) {}
