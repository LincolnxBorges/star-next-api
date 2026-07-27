package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.entity.AiToolInvocation;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.repository.AiToolInvocationRepository;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava a trilha de auditoria de tool-calls de forma síncrona. {@code REQUIRES_NEW} garante que o
 * registro de DENIED/ERROR persista independentemente de qualquer transação de negócio (que pode ter
 * revertido) — fail-closed auditável: nenhuma invocação passa sem rastro.
 */
@Component
@RequiredArgsConstructor
public class AiToolAuditor {

    private final AiToolInvocationRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(AiRequestScope scope, String toolName, AiInvocationOutcome outcome,
                       long durationMs, String message) {
        repository.save(AiToolInvocation.builder()
                .tenantId(scope.tenantId())
                .unitId(scope.unitId())
                .userId(scope.userId())
                .toolName(toolName)
                .outcome(outcome)
                .scopeKind(scope.scopeKind())
                .role(scope.role())
                .durationMs(durationMs)
                .message(truncate(message))
                .build());
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 500 ? message : message.substring(0, 500);
    }
}
