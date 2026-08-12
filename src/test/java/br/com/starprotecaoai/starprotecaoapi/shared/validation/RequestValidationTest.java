package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.UpdateContractStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.UpdateFinancialEntryStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.UpdatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.CreateSinistroRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.UpdateSinistroStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Consumer;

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

    // --- Funil público: endpoint ANÔNIMO, todo campo precisa de teto -------------------------------

    /**
     * O payload público tinha teto só nos UTM. Sem teto nos vizinhos, um campo de 1 MB passava a
     * validação, queimava as duas APIs pagas do lookup e só então estourava 409 no insert.
     */
    @Test
    void publicQuotation_everyFreeTextField_hasItsColumnLimit() {
        assertThat(validator.validate(publicQuotation(f -> f.customerName = "x".repeat(256))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("customerName");
        assertThat(validator.validate(publicQuotation(f -> f.customerEmail = "x".repeat(256))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("customerEmail");
        assertThat(validator.validate(publicQuotation(f -> f.customerPhone = "1".repeat(21))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("customerPhone");
        assertThat(validator.validate(publicQuotation(f -> f.cep = "1".repeat(10))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("cep");
        assertThat(validator.validate(publicQuotation(f -> f.street = "x".repeat(256))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("street");
        assertThat(validator.validate(publicQuotation(f -> f.number = "1".repeat(21))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("number");
        assertThat(validator.validate(publicQuotation(f -> f.plate = "ABC12345X")))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("plate");
    }

    /**
     * {@code complement}, {@code neighborhood} e {@code city} são o ponto sutil: {@code leads} aceita
     * 255 e {@code customer_addresses} só 100. O teto tem de ser o MENOR dos dois — espelhar os 255 de
     * {@code leads} deixaria o 409 vivo no caminho da cotação, e o limite efetivo passaria a depender
     * do resultado do lookup.
     */
    @Test
    void publicQuotation_addressFields_useTheTighterOfTheTwoDestinations() {
        assertThat(validator.validate(publicQuotation(f -> f.complement = "x".repeat(101))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("complement");
        assertThat(validator.validate(publicQuotation(f -> f.neighborhood = "x".repeat(101))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("neighborhood");
        assertThat(validator.validate(publicQuotation(f -> f.city = "x".repeat(101))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("city");

        // 100 é o limite, não 99: o teto espelha a coluna, não uma folga arbitrária.
        assertThat(validator.validate(publicQuotation(f -> f.city = "x".repeat(100)))).isEmpty();
    }

    /** O caso benigno que virava 409 ilegível: UF com 3 letras agora diz qual campo está errado. */
    @Test
    void publicQuotation_threeLetterState_isRejectedWithTheFieldName() {
        assertThat(validator.validate(publicQuotation(f -> f.state = "SPO")))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("state");
    }

    /** UTM continuam com o teto que já tinham — esta correção não os afrouxou. */
    @Test
    void publicQuotation_utmKeepTheir100CharCeiling() {
        assertThat(validator.validate(publicQuotation(f -> f.utmCampaign = "x".repeat(101))))
                .singleElement().extracting(v -> v.getPropertyPath().toString()).isEqualTo("utmCampaign");
        assertThat(validator.validate(publicQuotation(f -> {}))).isEmpty();
    }

    /** Campos mutáveis só para o teste montar variações legíveis de um payload válido. */
    private static final class PublicQuotationFields {
        private String customerName = "Maria Souza";
        private String customerEmail = "maria@exemplo.com";
        private String customerPhone = "15999998888";
        private String cep = "18000-000";
        private String street = "Rua das Palmeiras";
        private String number = "1234";
        private String complement = "Apto 12";
        private String neighborhood = "Centro";
        private String city = "Sorocaba";
        private String state = "SP";
        private String plate = "ABC1D34";
        private String utmCampaign = "lancamento";
    }

    private static PublicQuotationRequest publicQuotation(Consumer<PublicQuotationFields> customizer) {
        var f = new PublicQuotationFields();
        customizer.accept(f);
        return new PublicQuotationRequest(
                f.customerName, f.customerEmail, f.customerPhone,
                f.cep, f.street, f.number, f.complement, f.neighborhood, f.city, f.state,
                f.plate, UsageType.PARTICULAR, null,
                null, null, f.utmCampaign, null, null);
    }
}
