package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.UpdateCustomerRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.ConsentSource;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerAddressRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Preferências de notificação do associado (V55) pelo caminho do painel.
 *
 * <p>O que importa aqui não é o booleano — é a <b>prova do consentimento</b>. A Meta exige opt-in para
 * disparar template HSM e a LGPD exige poder demonstrá-lo; as duas perguntam "quando e por onde", e é
 * isso que {@code whatsappOptInAt}/{@code whatsappOptInSource} respondem.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomerServicePreferencesTest {

    @Mock private CustomerRepository customerRepository;
    @Mock private CustomerAddressRepository customerAddressRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private UnitRepository unitRepository;

    @InjectMocks private CustomerService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    private Customer existingCustomer() {
        Customer customer = Customer.builder()
                .name("Maria Associada").email("maria@example.com").phone("11988887777")
                .build();
        when(customerRepository.findByIdAndUnitId(customerId, unitId)).thenReturn(Optional.of(customer));
        when(customerRepository.save(any(Customer.class))).thenAnswer(i -> i.getArgument(0));
        return customer;
    }

    private static UpdateCustomerRequest prefs(Boolean email, Boolean whatsapp) {
        return new UpdateCustomerRequest(null, null, null, null, email, whatsapp);
    }

    /** O default do cadastro é a assimetria da V55: e-mail ligado (opt-out), WhatsApp desligado (opt-in). */
    @Test
    void newCustomerStartsWithEmailOnAndWhatsAppOff() {
        Customer customer = Customer.builder().name("Novo").email("n@x.com").phone("11").build();

        assertThat(customer.isNotifyEmail()).isTrue();
        assertThat(customer.isNotifyWhatsapp()).isFalse();
        assertThat(customer.getUnsubscribeToken()).isNotNull();
    }

    @Test
    void everyCustomerGetsADistinctUnsubscribeToken() {
        Customer a = Customer.builder().name("A").email("a@x.com").phone("11").build();
        Customer b = Customer.builder().name("B").email("b@x.com").phone("11").build();

        assertThat(a.getUnsubscribeToken()).isNotEqualTo(b.getUnsubscribeToken());
    }

    @Test
    void enablingWhatsAppFromThePanelStampsTheConsentProof() {
        Customer customer = existingCustomer();

        service.update(unitId, customerId, prefs(null, true));

        assertThat(customer.isNotifyWhatsapp()).isTrue();
        assertThat(customer.getWhatsappOptInAt()).isNotNull();
        assertThat(customer.getWhatsappOptInSource()).isEqualTo(ConsentSource.ADMIN);
    }

    /** Consentimento revogado não é consentimento antigo: manter a data faria um relatório mentir. */
    @Test
    void revokingWhatsAppClearsTheProofToo() {
        Customer customer = existingCustomer();
        customer.grantWhatsappConsent(ConsentSource.FUNIL_PUBLICO);

        service.update(unitId, customerId, prefs(null, false));

        assertThat(customer.isNotifyWhatsapp()).isFalse();
        assertThat(customer.getWhatsappOptInAt()).isNull();
        assertThat(customer.getWhatsappOptInSource()).isNull();
    }

    /**
     * Campo nulo = "não mexer". Se as preferências fossem primitivas no DTO, todo PUT que só corrige um
     * telefone desligaria os dois canais do associado.
     */
    @Test
    void anUpdateThatSaysNothingAboutNotificationsLeavesThemAlone() {
        Customer customer = existingCustomer();
        customer.grantWhatsappConsent(ConsentSource.ADMIN);

        service.update(unitId, customerId, new UpdateCustomerRequest("Maria A. Associada",
                null, null, null, null, null));

        assertThat(customer.isNotifyEmail()).isTrue();
        assertThat(customer.isNotifyWhatsapp()).isTrue();
        assertThat(customer.getWhatsappOptInAt()).isNotNull();
    }

    /** Religar o e-mail pelo painel limpa a data do opt-out — ela descreve um estado que acabou. */
    @Test
    void reEnablingEmailClearsTheOptOutDate() {
        Customer customer = existingCustomer();
        customer.setNotifyEmail(false);
        customer.setEmailOptOutAt(OffsetDateTime.now().minusDays(3));

        service.update(unitId, customerId, prefs(true, null));

        assertThat(customer.isNotifyEmail()).isTrue();
        assertThat(customer.getEmailOptOutAt()).isNull();
    }

    /**
     * Cotação digitada no painel carimba {@code ADMIN}: quem declara o consentimento é a operadora, que
     * o colheu fora do sistema. Landing e WhatsApp Flows carimbam {@code FUNIL_PUBLICO} — ver
     * {@code QuotationService#consentSourceOf}.
     */
    @Test
    void optInOnCreationStampsTheSourceThatTheEntryPointDeclared() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
        when(customerRepository.findByEmailAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.findByCpfAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.save(any(Customer.class))).thenAnswer(i -> i.getArgument(0));

        service.findOrCreateByEmail(tenantId, unitId, new CreateCustomerRequest(
                "João", "joao@example.com", "11988887777", null,
                new CreateCustomerAddressRequest("01001000", "Rua A", "1", null, "Centro", "SP", "SP"),
                true), ConsentSource.FUNIL_PUBLICO);

        ArgumentCaptor<Customer> captor = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).save(captor.capture());
        assertThat(captor.getValue().isNotifyWhatsapp()).isTrue();
        assertThat(captor.getValue().getWhatsappOptInSource()).isEqualTo(ConsentSource.FUNIL_PUBLICO);
    }

    /**
     * "Não perguntei" não pode virar consentimento: WhatsApp Flows e o painel constroem o DTO sem
     * caixa de aceite nenhuma, e o campo chega nulo.
     */
    @Test
    void aNullOptInIsNotConsent() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
        when(customerRepository.findByEmailAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.findByCpfAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.save(any(Customer.class))).thenAnswer(i -> i.getArgument(0));

        service.findOrCreateByEmail(tenantId, unitId, new CreateCustomerRequest(
                "João", "joao@example.com", "11988887777", null,
                new CreateCustomerAddressRequest("01001000", "Rua A", "1", null, "Centro", "SP", "SP"),
                null), ConsentSource.FUNIL_PUBLICO);

        ArgumentCaptor<Customer> captor = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).save(captor.capture());
        assertThat(captor.getValue().isNotifyWhatsapp()).isFalse();
        assertThat(captor.getValue().getWhatsappOptInAt()).isNull();
    }
}
