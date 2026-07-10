package br.com.starprotecaoai.starprotecaoapi.shared.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cobre {@link Sanitizer#headerFilename} — usado ao montar o header {@code Content-Disposition}
 * a partir de um nome de arquivo controlado pelo usuário (FileController / SinistroController).
 * Neutraliza CR/LF (header injection), aspas e barras que quebrariam o valor quoted-string.
 */
class SanitizerTest {

    @Test
    void headerFilename_stripsCrlfAndControlChars() {
        // tentativa de response splitting / injeção de header extra
        String malicious = "invoice.pdf\r\nSet-Cookie: x=1";
        String cleaned = Sanitizer.headerFilename(malicious);
        assertThat(cleaned).doesNotContain("\r").doesNotContain("\n");
        assertThat(cleaned).isEqualTo("invoice.pdfSet-Cookie: x=1");
    }

    @Test
    void headerFilename_stripsQuotesAndSlashes() {
        assertThat(Sanitizer.headerFilename("a\"b/c\\d.pdf")).isEqualTo("abcd.pdf");
    }

    @Test
    void headerFilename_keepsNormalNames() {
        assertThat(Sanitizer.headerFilename("documento-2026.pdf")).isEqualTo("documento-2026.pdf");
    }

    @Test
    void headerFilename_fallsBackWhenNullOrEmpty() {
        assertThat(Sanitizer.headerFilename(null)).isEqualTo("download");
        assertThat(Sanitizer.headerFilename("   ")).isEqualTo("download");
        assertThat(Sanitizer.headerFilename("\"\"")).isEqualTo("download");
    }

    @Test
    void safePathSegment_neutralizesTraversalAndSeparators() {
        // '..' e '/' não podem escapar do prefixo do tenant na key do S3
        assertThat(Sanitizer.safePathSegment("../../etc/passwd")).doesNotContain("..").doesNotContain("/");
        assertThat(Sanitizer.safePathSegment("a/b")).isEqualTo("a_b");
        assertThat(Sanitizer.safePathSegment("x..y")).isEqualTo("x_y");
    }

    @Test
    void safePathSegment_keepsSafeNamesAndExtension() {
        assertThat(Sanitizer.safePathSegment("laudo_2026.pdf")).isEqualTo("laudo_2026.pdf");
    }

    @Test
    void safePathSegment_truncatesAndFallsBack() {
        assertThat(Sanitizer.safePathSegment("a".repeat(150))).hasSize(100);
        assertThat(Sanitizer.safePathSegment(null)).isEqualTo("file");
        assertThat(Sanitizer.safePathSegment("///")).isEqualTo("___");
    }
}
