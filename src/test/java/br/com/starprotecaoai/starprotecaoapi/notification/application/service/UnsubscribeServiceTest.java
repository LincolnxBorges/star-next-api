package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** O descadastro público: estreito, reversível e idempotente — porque a credencial é só um link. */
@ExtendWith(MockitoExtension.class)
class UnsubscribeServiceTest {

    @Mock private CustomerRepository customerRepository;
    @InjectMocks private UnsubscribeService service;

    private final UUID token = UUID.randomUUID();

    private Customer customer(boolean notifyEmail, boolean notifyWhatsapp) {
        Tenant tenant = new Tenant();
        tenant.setName("Operadora X");
        tenant.setPrimaryColor("#FF8800");
        tenant.setLogoUrl("javascript:alert(1)");
        Customer customer = Customer.builder()
                .tenant(tenant)
                .email("joao.silva@gmail.com")
                .notifyEmail(notifyEmail)
                .notifyWhatsapp(notifyWhatsapp)
                .unsubscribeToken(token)
                .build();
        if (notifyWhatsapp) {
            customer.setWhatsappOptInAt(OffsetDateTime.now());
        }
        return customer;
    }

    @Test
    void previewDoesNotChangeAnything() {
        Customer customer = customer(true, false);
        when(customerRepository.findByUnsubscribeToken(token)).thenReturn(Optional.of(customer));

        var page = service.preview(token).orElseThrow();

        assertThat(page.optedOut()).isFalse();
        assertThat(customer.isNotifyEmail()).isTrue();
        verify(customerRepository, never()).save(customer);
    }

    /**
     * O GET é o que um scanner de e-mail corporativo dispara sozinho, pré-carregando cada link antes
     * de o destinatário abrir a mensagem. Se ele efetivasse, a plataforma descadastraria associados
     * que nunca clicaram — por isso este teste vale mais do que parece.
     */
    @Test
    void unsubscribeTurnsOffEmailAndStampsTheDate() {
        Customer customer = customer(true, false);
        when(customerRepository.findByUnsubscribeToken(token)).thenReturn(Optional.of(customer));

        var page = service.unsubscribe(token).orElseThrow();

        assertThat(page.optedOut()).isTrue();
        assertThat(customer.isNotifyEmail()).isFalse();
        assertThat(customer.getEmailOptOutAt()).isNotNull();
        verify(customerRepository).save(customer);
    }

    /**
     * O link chegou por e-mail e é sobre e-mail. Derrubar junto o WhatsApp seria decidir pelo associado
     * um consentimento que ele deu noutro lugar — e apagar a prova dele de quebra.
     */
    @Test
    void unsubscribeDoesNotTouchTheWhatsAppConsent() {
        Customer customer = customer(true, true);
        when(customerRepository.findByUnsubscribeToken(token)).thenReturn(Optional.of(customer));

        service.unsubscribe(token);

        assertThat(customer.isNotifyWhatsapp()).isTrue();
        assertThat(customer.getWhatsappOptInAt()).isNotNull();
    }

    /** O cliente de e-mail pode repetir o POST de um clique; o segundo não pode reescrever a data. */
    @Test
    void unsubscribeIsIdempotentAndKeepsTheFirstOptOutDate() {
        Customer customer = customer(false, false);
        OffsetDateTime firstOptOut = OffsetDateTime.now().minusDays(30);
        customer.setEmailOptOutAt(firstOptOut);
        when(customerRepository.findByUnsubscribeToken(token)).thenReturn(Optional.of(customer));

        var page = service.unsubscribe(token).orElseThrow();

        assertThat(page.optedOut()).isTrue();
        assertThat(customer.getEmailOptOutAt()).isEqualTo(firstOptOut);
        verify(customerRepository, never()).save(customer);
    }

    @Test
    void unknownTokenResolvesToNothing() {
        when(customerRepository.findByUnsubscribeToken(token)).thenReturn(Optional.empty());

        assertThat(service.preview(token)).isEmpty();
        assertThat(service.unsubscribe(token)).isEmpty();
    }

    /** A página herda as sanitizações do e-mail: os valores vêm do banco e terminam num src/style. */
    @Test
    void brandingOnThePageIsSanitized() {
        when(customerRepository.findByUnsubscribeToken(token)).thenReturn(Optional.of(customer(true, false)));

        var page = service.preview(token).orElseThrow();

        assertThat(page.brandLogoUrl()).isNull();
        assertThat(page.brandPrimaryColor()).isEqualTo("#FF8800");
    }

    /** Link vazado não pode virar vazamento do endereço — mas a pessoa precisa reconhecer qual é. */
    @Test
    void emailIsMasked() {
        assertThat(UnsubscribeService.maskEmail("joao.silva@gmail.com")).isEqualTo("jo***@gmail.com");
        assertThat(UnsubscribeService.maskEmail("ab@x.com")).isEqualTo("***@x.com");
        assertThat(UnsubscribeService.maskEmail("sem-arroba")).isEqualTo("***");
        assertThat(UnsubscribeService.maskEmail(null)).isNull();
    }
}
