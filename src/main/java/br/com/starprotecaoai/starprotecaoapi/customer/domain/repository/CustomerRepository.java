package br.com.starprotecaoai.starprotecaoapi.customer.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerNotificationPreferences;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByIdAndUnitId(UUID id, UUID unitId);

    @Query("SELECT c FROM Customer c WHERE c.unit.id = :unitId AND lower(c.email) = lower(:email)")
    Optional<Customer> findByEmailAndUnitId(String email, UUID unitId);

    Optional<Customer> findByCpfAndUnitId(String cpf, UUID unitId);

    // Dedup por TENANT — casa com os índices únicos idx_customers_tenant_email/cpf (V12);
    // exclui soft-deleted (deleted_at), como os próprios índices parciais.
    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId AND lower(c.email) = lower(:email) AND c.deletedAt IS NULL")
    Optional<Customer> findByEmailAndTenantId(String email, UUID tenantId);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId AND c.cpf = :cpf AND c.deletedAt IS NULL")
    Optional<Customer> findByCpfAndTenantId(String cpf, UUID tenantId);

    @Query("SELECT c FROM Customer c WHERE c.id = :id AND c.tenant.id = :tenantId AND c.deletedAt IS NULL")
    Optional<Customer> findByIdAndTenantId(UUID id, UUID tenantId);

    Page<Customer> findAllByUnitId(UUID unitId, Pageable pageable);

    @Query("""
            SELECT c FROM Customer c
            WHERE c.unit.id = :unitId
            AND (lower(c.name) LIKE lower(concat('%', :search, '%'))
                 OR lower(c.email) LIKE lower(concat('%', :search, '%'))
                 OR c.phone LIKE concat('%', :search, '%')
                 OR c.cpf LIKE concat('%', :search, '%'))
            """)
    Page<Customer> searchByUnitId(UUID unitId, String search, Pageable pageable);

    /**
     * Preferências de notificação do associado, para o módulo de notificação decidir os canais.
     *
     * <p>Devolve {@link Optional#empty()} para associado <b>soft-deleted</b>: o
     * {@code @SQLRestriction("deleted_at IS NULL")} da entidade vale aqui como em qualquer consulta
     * JPQL. O {@code NotificationService} trata esse vazio como "não notificar", e é o comportamento
     * certo — apagar o cadastro e continuar recebendo e-mail é o tipo de coisa que vira reclamação na
     * ANPD.
     *
     * <p><b>Escopado por tenant</b>, ainda que o {@code customerId} venha de um evento de domínio que já
     * nasceu dentro do escopo validado. O par não é redundância cerimonial: esta projeção devolve o
     * {@code unsubscribeToken}, que o {@code NotificationService} embute no e-mail — um id trocado
     * colocaria o token de descadastro de um associado dentro da mensagem de outro. O escopo custa uma
     * cláusula e transforma "é seguro porque quem chama é cuidadoso" em invariante verificável. Ambos
     * os campos já chegam materializados no evento, então nada precisa ser carregado no listener.
     */
    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerNotificationPreferences(
                c.id, c.notifyEmail, c.notifyWhatsapp, c.unsubscribeToken)
            from Customer c
            where c.id = :customerId and c.tenant.id = :tenantId
            """)
    Optional<CustomerNotificationPreferences> findNotificationPreferences(@Param("customerId") UUID customerId,
                                                                          @Param("tenantId") UUID tenantId);

    /**
     * Lookup do endpoint público de descadastro. O token é a única credencial que aquele fluxo tem —
     * o associado não tem conta na plataforma contra a qual autenticar.
     */
    Optional<Customer> findByUnsubscribeToken(UUID unsubscribeToken);

    long countByTenantId(UUID tenantId);

    long countByUnitId(UUID unitId);
}
