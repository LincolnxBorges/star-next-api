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
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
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
                VehicleCategory.NORMAL, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("-100"), null);
        assertThat(validator.validate(negativeFee)).isNotEmpty();

        var negativeAdhesion = new UpdatePricingRuleRequest(
                VehicleCategory.NORMAL, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("189.90"),
                new BigDecimal("-500"));
        assertThat(validator.validate(negativeAdhesion)).isNotEmpty();

        // PUT é substituição completa: só a adesão é opcional (nula = regra sem adesão)
        var withoutAdhesion = new UpdatePricingRuleRequest(
                VehicleCategory.NORMAL, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("189.90"), null);
        assertThat(validator.validate(withoutAdhesion)).isEmpty();

        var partial = new UpdatePricingRuleRequest(null, null, null, new BigDecimal("189.90"), null);
        assertThat(validator.validate(partial)).isNotEmpty();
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
        rejectsOnly("customerName", publicQuotation(f -> f.customerName = "x".repeat(256)));
        rejectsOnly("customerEmail", publicQuotation(f -> f.customerEmail = "x".repeat(256)));
        rejectsOnly("customerPhone", publicQuotation(f -> f.customerPhone = "1".repeat(21)));
        rejectsOnly("cep", publicQuotation(f -> f.cep = "1".repeat(10)));
        rejectsOnly("street", publicQuotation(f -> f.street = "x".repeat(256)));
        rejectsOnly("number", publicQuotation(f -> f.number = "1".repeat(21)));
        rejectsOnly("plate", publicQuotation(f -> f.plate = "ABC12345X"));
    }

    /**
     * {@code complement}, {@code neighborhood} e {@code city} são o ponto sutil: {@code leads} aceita
     * 255 e {@code customer_addresses} só 100. O teto tem de ser o MENOR dos dois — espelhar os 255 de
     * {@code leads} deixaria o 409 vivo no caminho da cotação, e o limite efetivo passaria a depender
     * do resultado do lookup.
     */
    @Test
    void publicQuotation_addressFields_useTheTighterOfTheTwoDestinations() {
        rejectsOnly("complement", publicQuotation(f -> f.complement = "x".repeat(101)));
        rejectsOnly("neighborhood", publicQuotation(f -> f.neighborhood = "x".repeat(101)));
        rejectsOnly("city", publicQuotation(f -> f.city = "x".repeat(101)));

        // 100 é o limite, não 99: o teto espelha a coluna, não uma folga arbitrária.
        accepts(publicQuotation(f -> f.city = "x".repeat(100)));
    }

    /** O caso benigno que virava 409 ilegível: UF com 3 letras agora diz qual campo está errado. */
    @Test
    void publicQuotation_threeLetterState_isRejectedWithTheFieldName() {
        rejectsOnly("state", publicQuotation(f -> f.state = "SPO"));
    }

    // --- Formato: o servidor deixou de delegar isso ao navegador ---------------------------------
    // As regras já rodavam no zod da landing e no controller autenticado, e em nenhum dos dois no
    // caminho público. Um chamador direto não executa JavaScript.

    /**
     * A placa é a que custa dinheiro: malformada, ela ainda era enviada ao lookup e gastava as duas
     * APIs pagas para receber um "não encontrado" que o regex responde de graça.
     */
    @Test
    void publicQuotation_plate_acceptsBothBrazilianFormatsAndRejectsGarbage() {
        accepts(publicQuotation(f -> f.plate = "ABC1D23"));  // Mercosul
        accepts(publicQuotation(f -> f.plate = "ABC1234"));  // antiga
        accepts(publicQuotation(f -> f.plate = "ABC-1234")); // hífen normalizado pelo validador
        accepts(publicQuotation(f -> f.plate = "abc1d23"));  // caixa normalizada pelo validador

        rejectsOnly("plate", publicQuotation(f -> f.plate = "XX"));
        rejectsOnly("plate", publicQuotation(f -> f.plate = "1234567"));
    }

    /** Máscara é aceita (o validador olha só os dígitos); o que cai é o número inutilizável. */
    @Test
    void publicQuotation_phoneAndCep_acceptMasksAndRejectWrongLength() {
        accepts(publicQuotation(f -> f.customerPhone = "(15) 99999-8888"));
        accepts(publicQuotation(f -> f.customerPhone = "1533334444"));
        rejectsOnly("customerPhone", publicQuotation(f -> f.customerPhone = "999998888"));

        accepts(publicQuotation(f -> f.cep = "18000-000"));
        accepts(publicQuotation(f -> f.cep = "18000000"));
        rejectsOnly("cep", publicQuotation(f -> f.cep = "1800000"));
    }

    /**
     * O único campo em que o servidor é MAIS estrito que a landing, que hoje só confere o tamanho 2:
     * {@code XX} tem duas letras e não é UF nenhuma.
     */
    @Test
    void publicQuotation_state_mustBeARealUf() {
        accepts(publicQuotation(f -> f.state = "SP"));
        accepts(publicQuotation(f -> f.state = "sp"));
        rejectsOnly("state", publicQuotation(f -> f.state = "XX"));
    }

    /** E-mail continua OPCIONAL — o backend gera um placeholder único quando falta. */
    @Test
    void publicQuotation_emailIsOptionalButMustLookLikeAnEmailWhenPresent() {
        accepts(publicQuotation(f -> f.customerEmail = null));
        accepts(publicQuotation(f -> f.customerEmail = ""));
        rejectsOnly("customerEmail", publicQuotation(f -> f.customerEmail = "nao-e-email"));
    }

    /** UTM continuam com o teto que já tinham — esta correção não os afrouxou. */
    @Test
    void publicQuotation_utmKeepTheir100CharCeiling() {
        rejectsOnly("utmCampaign", publicQuotation(f -> f.utmCampaign = "x".repeat(101)));
        accepts(publicQuotation(f -> {}));
    }

    /**
     * Todas as violações apontam para ESTE campo. Não é {@code singleElement}: um campo pode reprovar
     * em duas constraints ao mesmo tempo — {@code "SPO"} viola {@code @Size} e {@code @UF} —, e o que
     * importa é que nenhum outro campo entrou na conta.
     */
    private static void rejectsOnly(String field, PublicQuotationRequest request) {
        assertThat(validator.validate(request))
                .isNotEmpty()
                .extracting(v -> v.getPropertyPath().toString())
                .containsOnly(field);
    }

    private static void accepts(PublicQuotationRequest request) {
        assertThat(validator.validate(request)).isEmpty();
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
                null, null, f.utmCampaign, null, null, null);
    }
}
