package br.com.starprotecaoai.starprotecaoapi.quotation.api;

import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Preço manual (cotação sem regra de preço) é decisão de gestão: SELLER não define o próprio preço. */
class QuotationControllerManualPricingTest {

    private static CustomUserDetails user(String role, boolean platformAdmin) {
        return new CustomUserDetails(UUID.randomUUID(), "u@x.com", "", UUID.randomUUID(), role,
                List.of(UUID.randomUUID()), true, platformAdmin);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN", "MANAGER"})
    void gestaoPodeInformarPrecoManual(String role) {
        assertThat(QuotationController.canPriceManually(user(role, false))).isTrue();
    }

    @Test
    void sellerNaoPode() {
        assertThat(QuotationController.canPriceManually(user("SELLER", false))).isFalse();
    }

    @Test
    void platformAdminPode() {
        assertThat(QuotationController.canPriceManually(user(null, true))).isTrue();
    }
}
