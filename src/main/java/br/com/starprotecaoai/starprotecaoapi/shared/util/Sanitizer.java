package br.com.starprotecaoai.starprotecaoapi.shared.util;

public final class Sanitizer {

    private Sanitizer() {}

    public static String digitsOnly(String value) {
        return value == null ? null : value.replaceAll("\\D", "");
    }

    public static String normalizeEmail(String value) {
        return value == null ? null : value.trim().toLowerCase();
    }

    public static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    /**
     * Neutraliza um nome de arquivo controlado pelo usuário antes de embuti-lo num header
     * {@code Content-Disposition} montado por concatenação: remove CR/LF e demais caracteres de
     * controle (evita header injection / response splitting), aspas e barras (que quebrariam o
     * valor quoted-string do header). Retorna {@code "download"} quando nada sobra.
     */
    public static String headerFilename(String value) {
        if (value == null) {
            return "download";
        }
        String cleaned = value.replaceAll("[\\p{Cntrl}\"\\\\/]", "").trim();
        return cleaned.isEmpty() ? "download" : cleaned;
    }

    /**
     * Torna seguro um segmento controlado pelo usuário antes de compô-lo numa key de storage (S3):
     * whitelist {@code [A-Za-z0-9._-]} (qualquer outro caractere — inclusive {@code '/'} e caracteres
     * de controle — vira {@code '_'}), colapsa sequências de pontos (mata {@code '..'} de path
     * traversal) e trunca em 100. Defesa em profundidade contra escapar do prefixo do tenant no bucket.
     * Retorna {@code "file"} quando nada sobra.
     */
    public static String safePathSegment(String value) {
        if (value == null) {
            return "file";
        }
        String cleaned = value.replaceAll("[^A-Za-z0-9._-]", "_")
                .replaceAll("\\.{2,}", "_");
        if (cleaned.length() > 100) {
            cleaned = cleaned.substring(0, 100);
        }
        return cleaned.isBlank() ? "file" : cleaned;
    }
}
