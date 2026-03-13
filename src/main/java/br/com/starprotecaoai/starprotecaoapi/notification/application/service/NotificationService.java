package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
public class NotificationService {

    private final Optional<EmailService> emailService;
    private final WhatsAppService whatsAppService;

    @Autowired
    public NotificationService(Optional<EmailService> emailService, WhatsAppService whatsAppService) {
        this.emailService = emailService;
        this.whatsAppService = whatsAppService;
    }

    public void notifySinistroStatusChange(String customerName, String customerEmail,
                                            String customerPhone, String claimNumber,
                                            SinistroStatus newStatus) {
        String subject = sinistroEmailSubject(newStatus);
        String statusMessage = sinistroStatusMessage(newStatus);

        Map<String, Object> variables = Map.of(
                "customerName", customerName,
                "claimNumber", claimNumber,
                "statusMessage", statusMessage
        );
        emailService.ifPresentOrElse(
                service -> service.send(customerEmail, subject, "sinistro-status", variables),
                () -> log.warn("Email not configured, skipping notification to {}", customerEmail)
        );

        String whatsAppMessage = String.format(
                "Ola %s! %s (Sinistro %s). Star Protecao.",
                customerName, statusMessage, claimNumber);
        whatsAppService.send(customerPhone, whatsAppMessage);
    }

    public void notifyContractStatusChange(String customerName, String customerEmail,
                                            String customerPhone, String contractNumber,
                                            ContractStatus newStatus) {
        String subject = contractEmailSubject(newStatus);
        String statusMessage = contractStatusMessage(newStatus);

        Map<String, Object> variables = Map.of(
                "customerName", customerName,
                "contractNumber", contractNumber,
                "statusMessage", statusMessage
        );
        emailService.ifPresentOrElse(
                service -> service.send(customerEmail, subject, "contract-status", variables),
                () -> log.warn("Email not configured, skipping notification to {}", customerEmail)
        );

        String whatsAppMessage = String.format(
                "Ola %s! %s (Contrato %s). Star Protecao.",
                customerName, statusMessage, contractNumber);
        whatsAppService.send(customerPhone, whatsAppMessage);
    }

    private String sinistroEmailSubject(SinistroStatus status) {
        return switch (status) {
            case EM_ANALISE -> "Seu sinistro esta em analise";
            case APROVADO -> "Seu sinistro foi aprovado";
            case NEGADO -> "Atualizacao sobre seu sinistro";
            case PAGO -> "Pagamento do sinistro realizado";
            default -> "Atualizacao do sinistro";
        };
    }

    private String sinistroStatusMessage(SinistroStatus status) {
        return switch (status) {
            case EM_ANALISE -> "Seu sinistro foi recebido e esta em analise pela nossa equipe.";
            case APROVADO -> "Seu sinistro foi analisado e aprovado.";
            case NEGADO -> "Apos analise, seu sinistro nao foi aprovado. Entre em contato para mais detalhes.";
            case PAGO -> "O pagamento referente ao seu sinistro foi realizado.";
            default -> "O status do seu sinistro foi atualizado.";
        };
    }

    private String contractEmailSubject(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi ativado";
            case SUSPENDED -> "Seu contrato foi suspenso";
            case CANCELLED -> "Seu contrato foi cancelado";
        };
    }

    private String contractStatusMessage(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi ativado com sucesso. Voce ja esta protegido!";
            case SUSPENDED -> "Seu contrato foi suspenso temporariamente. Entre em contato para mais informacoes.";
            case CANCELLED -> "Seu contrato foi cancelado. Entre em contato caso tenha duvidas.";
        };
    }
}
