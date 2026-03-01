package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.WhatsAppClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class WhatsAppService {

    private final WhatsAppClient whatsAppClient;

    public void send(String phone, String message) {
        if (phone == null || phone.isBlank()) {
            return;
        }
        whatsAppClient.sendMessage(phone, message);
    }
}
