package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationBranding;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * O descadastro do associado — o outro lado do link que o rodapé do e-mail passou a mostrar (V55).
 *
 * <h2>Por que o token é a única credencial</h2>
 * <b>Não existe área do associado.</b> O painel é da operadora e o funil público é anônimo; não há
 * login contra o qual autenticar quem clica. O token é um UUID aleatório por associado, entregue no
 * e-mail que só ele recebe — a mesma construção que qualquer newsletter usa, e a única compatível com
 * "um clique" no botão nativo do Gmail.
 *
 * <p>Consequência assumida: quem tem o link consegue descadastrar. Por isso o efeito é <b>estreito e
 * reversível</b> — desliga um canal de aviso, não apaga cadastro, não cancela contrato, não expõe
 * dado (o e-mail aparece mascarado na página). O pior caso de um link vazado é o associado parar de
 * receber e-mail e a operadora religar pelo painel.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnsubscribeService {

    private final CustomerRepository customerRepository;

    /**
     * O que a página de descadastro mostra.
     *
     * @param recipientEmail mascarado ({@code jo***@gmail.com}). Mostrar o endereço inteiro
     *                       transformaria um link vazado em vazamento de dado pessoal; mostrar nada
     *                       deixaria a pessoa sem saber qual dos e-mails dela está sendo desligado.
     * @param optedOut       {@code true} quando o e-mail já está desligado — na página de confirmação
     *                       isso significa "você já havia se descadastrado", e é o que torna o segundo
     *                       clique inofensivo.
     */
    public record UnsubscribePage(String brandName, String brandLogoUrl, String brandPrimaryColor,
                                  String recipientEmail, boolean optedOut) {}

    /** Passo 1: só lê. É o GET, que um scanner de e-mail corporativo dispara sozinho. */
    @Transactional(readOnly = true)
    public Optional<UnsubscribePage> preview(UUID token) {
        return customerRepository.findByUnsubscribeToken(token).map(this::toPage);
    }

    /**
     * Passo 2: efetiva. É o POST — do botão da página ou do "cancelar inscrição" nativo do cliente de
     * e-mail (RFC 8058).
     *
     * <p><b>Desliga o e-mail, e só ele.</b> O link chegou por e-mail e é sobre e-mail; derrubar junto o
     * WhatsApp seria decidir pelo associado um consentimento que ele deu noutro lugar. O caminho para
     * revogar o WhatsApp é o próprio WhatsApp, onde a Meta oferece bloquear o número.
     *
     * <p>Idempotente de propósito: clicar duas vezes, ou o cliente de e-mail repetir o POST, devolve a
     * mesma página. {@code emailOptOutAt} preserva a data do <b>primeiro</b> descadastro, que é a que
     * vale como registro.
     */
    @Transactional
    public Optional<UnsubscribePage> unsubscribe(UUID token) {
        return customerRepository.findByUnsubscribeToken(token).map(customer -> {
            if (customer.isNotifyEmail()) {
                customer.setNotifyEmail(false);
                customer.setEmailOptOutAt(OffsetDateTime.now());
                customerRepository.save(customer);
                log.info("Associado {} descadastrado dos e-mails de notificação", customer.getId());
            }
            return toPage(customer);
        });
    }

    private UnsubscribePage toPage(Customer customer) {
        // Dentro da transação: tenant é LAZY e é aqui que ele pode ser tocado.
        var tenant = customer.getTenant();
        return new UnsubscribePage(
                tenant.getName(),
                // Mesmas sanitizações do e-mail, e pelo mesmo motivo: os valores vêm do banco e
                // terminam dentro de um src/style em HTML servido a terceiros.
                NotificationBranding.safeLogoUrl(tenant.getLogoUrl()),
                NotificationBranding.safePrimaryColor(tenant.getPrimaryColor()),
                maskEmail(customer.getEmail()),
                !customer.isNotifyEmail());
    }

    /** {@code joao.silva@gmail.com} → {@code jo***@gmail.com}. Endereço curto vira {@code ***@dominio}. */
    static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at < 0) {
            return "***";
        }
        String local = email.substring(0, at);
        String domain = email.substring(at);
        if (local.length() <= 2) {
            return "***" + domain;
        }
        return local.substring(0, 2) + "***" + domain;
    }
}
