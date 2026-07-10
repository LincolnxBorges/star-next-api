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
}
