package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sanitização do branding. Não é preciosismo estético: estes valores vêm do banco e são concatenados
 * dentro de um atributo {@code style} e de um {@code src} num HTML que a plataforma envia a terceiros.
 */
class NotificationBrandingTest {

    private NotificationContext contextWith(String primaryColor, String logoUrl) {
        return new NotificationContext(UUID.randomUUID(), "Operadora X", logoUrl, primaryColor,
                null, null, UUID.randomUUID(), "Matriz", "1133334444", "contato@op.com.br",
                "Av. Central, 100 · Campinas/SP", "34.812.907/0001-55", null, null, false);
    }

    @Test
    void acceptsAWellFormedHexColor() {
        Map<String, Object> vars = NotificationBranding.apply(Map.of(), contextWith("#FF8800", null), NotificationType.SINISTRO_STATUS);
        assertThat(vars).containsEntry("brandPrimaryColor", "#FF8800");
    }

    /** CSS injection: sem validação, isto vira uma declaração extra dentro do style do cabeçalho. */
    @Test
    void rejectsColorThatIsNotStrictlyHex() {
        assertThat(NotificationBranding.safePrimaryColor("red; background:url(https://evil/x)"))
                .isEqualTo(NotificationBranding.DEFAULT_PRIMARY_COLOR);
        assertThat(NotificationBranding.safePrimaryColor("#fff"))
                .isEqualTo(NotificationBranding.DEFAULT_PRIMARY_COLOR);
        assertThat(NotificationBranding.safePrimaryColor(null))
                .isEqualTo(NotificationBranding.DEFAULT_PRIMARY_COLOR);
    }

    @Test
    void acceptsOnlyHttpsLogos() {
        assertThat(NotificationBranding.safeLogoUrl("https://cdn.op.com.br/logo.png"))
                .isEqualTo("https://cdn.op.com.br/logo.png");
        assertThat(NotificationBranding.safeLogoUrl("javascript:alert(1)")).isNull();
        assertThat(NotificationBranding.safeLogoUrl("http://cdn.op.com.br/logo.png")).isNull();
        assertThat(NotificationBranding.safeLogoUrl("https://cdn.op\" onerror=\"alert(1)")).isNull();
    }

    /** Logo descartado degrada para o nome em texto — o e-mail sai, só sem imagem. */
    @Test
    void discardedLogoLeavesTheNameToRender() {
        Map<String, Object> vars = NotificationBranding.apply(Map.of(), contextWith(null, "javascript:alert(1)"), NotificationType.SINISTRO_STATUS);

        assertThat(vars.get("brandLogoUrl")).isNull();
        assertThat(vars).containsEntry("brandName", "Operadora X");
    }

    @Test
    void carriesUnitContactToTheFooterWithoutMutatingTheCallersMap() {
        Map<String, Object> original = Map.of("customerName", "Maria");
        Map<String, Object> vars = NotificationBranding.apply(original, contextWith("#1a237e", null), NotificationType.SINISTRO_STATUS);

        assertThat(vars).containsEntry("customerName", "Maria")
                .containsEntry("unitName", "Matriz")
                .containsEntry("unitPhone", "1133334444")
                .containsEntry("unitEmail", "contato@op.com.br");
        assertThat(original).hasSize(1);
    }
}
