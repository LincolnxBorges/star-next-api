package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.UpdateContractStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.UpdateFinancialEntryStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.UpdatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.CreateSinistroRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.UpdateSinistroStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cobre o lote mecânico de P2: valores inválidos nesses DTOs agora falham na validação (→ 400),
 * em vez de estourar 409 no banco (cancellationReason longo) ou persistir valor negativo (pricing).
 */
class RequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setup() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void financialCancellationReason_over255_isRejected() {
        var tooLong = new UpdateFinancialEntryStatusRequest(
                FinancialEntryStatus.CANCELADO, "x".repeat(256));
        assertThat(validator.validate(tooLong)).isNotEmpty();

        var ok = new UpdateFinancialEntryStatusRequest(
                FinancialEntryStatus.CANCELADO, "x".repeat(255));
        assertThat(validator.validate(ok)).isEmpty();
    }

    @Test
    void pricingRule_negativeValues_areRejected() {
        var negativeFee = new UpdatePricingRuleRequest(
                null, null, null, new BigDecimal("-100"), null);
        assertThat(validator.validate(negativeFee)).isNotEmpty();

        var negativeQuota = new UpdatePricingRuleRequest(
                null, null, null, null, new BigDecimal("-500"));
        assertThat(validator.validate(negativeQuota)).isNotEmpty();

        // update parcial válido: campos null são permitidos (ignorados no service)
        var partialValid = new UpdatePricingRuleRequest(
                null, null, null, new BigDecimal("189.90"), null);
        assertThat(validator.validate(partialValid)).isEmpty();
    }

    @Test
    void contractReason_over500_isRejected() {
        var tooLong = new UpdateContractStatusRequest(
                ContractStatus.CANCELLED, "x".repeat(501));
        assertThat(validator.validate(tooLong)).isNotEmpty();

        var ok = new UpdateContractStatusRequest(
                ContractStatus.CANCELLED, "x".repeat(500));
        assertThat(validator.validate(ok)).isEmpty();

        // reason null é permitido (validado no service apenas p/ SUSPENDED/CANCELLED)
        var nullReason = new UpdateContractStatusRequest(ContractStatus.ACTIVE, null);
        assertThat(validator.validate(nullReason)).isEmpty();
    }

    @Test
    void sinistro_futureDateAndNegativeAmounts_areRejected() {
        var future = new CreateSinistroRequest(
                UUID.randomUUID(), SinistroType.COLISAO, "Batida",
                OffsetDateTime.now().plusDays(1), null, null);
        assertThat(validator.validate(future)).isNotEmpty(); // occurredAt futuro

        var negativeEstimate = new CreateSinistroRequest(
                UUID.randomUUID(), SinistroType.COLISAO, "Batida",
                OffsetDateTime.now(), null, new BigDecimal("-1"));
        assertThat(validator.validate(negativeEstimate)).isNotEmpty();

        var ok = new CreateSinistroRequest(
                UUID.randomUUID(), SinistroType.COLISAO, "Batida",
                OffsetDateTime.now(), null, new BigDecimal("1500.00"));
        assertThat(validator.validate(ok)).isEmpty();
    }

    @Test
    void sinistro_negativeApprovedAmount_isRejected() {
        var negative = new UpdateSinistroStatusRequest(
                SinistroStatus.APROVADO, new BigDecimal("-5000"), null);
        assertThat(validator.validate(negative)).isNotEmpty();

        // approvedAmount null é permitido na validação (exigido no service só ao APROVAR)
        var nullAmount = new UpdateSinistroStatusRequest(SinistroStatus.EM_ANALISE, null, null);
        assertThat(validator.validate(nullAmount)).isEmpty();
    }
}
