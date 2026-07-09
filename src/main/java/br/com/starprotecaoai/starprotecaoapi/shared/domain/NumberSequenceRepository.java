package br.com.starprotecaoai.starprotecaoapi.shared.domain;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Contador atômico por (tenant, escopo, ano), usado para gerar números sequenciais
 * (contract_number, claim_number) sem race. O upsert {@code INSERT ... ON CONFLICT DO UPDATE
 * ... RETURNING} incrementa e devolve o próximo valor em uma única instrução, sob lock de linha
 * do Postgres — elimina o {@code MAX+1} read-then-write que causava 409 espúrio em criações concorrentes.
 */
@Repository
public class NumberSequenceRepository {

    @PersistenceContext
    private EntityManager em;

    /**
     * Próximo valor da sequência (>= 1) para a chave (tenant, scope, year). Deve rodar dentro da
     * transação de quem gera o número — se essa transação sofrer rollback, o incremento reverte junto.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long nextValue(UUID tenantId, String scope, int year) {
        Object result = em.createNativeQuery("""
                INSERT INTO number_sequence (tenant_id, scope, year, counter)
                VALUES (:tenantId, :scope, :year, 1)
                ON CONFLICT (tenant_id, scope, year)
                DO UPDATE SET counter = number_sequence.counter + 1
                RETURNING counter
                """)
                .setParameter("tenantId", tenantId)
                .setParameter("scope", scope)
                .setParameter("year", year)
                .getSingleResult();
        return ((Number) result).longValue();
    }
}
