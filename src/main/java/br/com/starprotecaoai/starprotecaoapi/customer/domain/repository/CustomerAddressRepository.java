package br.com.starprotecaoai.starprotecaoapi.customer.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.CustomerAddress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerAddressRepository extends JpaRepository<CustomerAddress, UUID> {

    List<CustomerAddress> findAllByCustomerId(UUID customerId);

    Optional<CustomerAddress> findByIdAndCustomerId(UUID id, UUID customerId);

    Optional<CustomerAddress> findByCustomerIdAndMainTrue(UUID customerId);

    // Defensivo: mesmo antes da V41 garantir 1 único main por cliente, nunca estoura
    // IncorrectResultSizeDataAccessException se houver duplicatas legadas.
    Optional<CustomerAddress> findFirstByCustomerIdAndMainTrueOrderByCreatedAtDesc(UUID customerId);

    @Query("SELECT a FROM CustomerAddress a WHERE a.customer.id IN :customerIds AND a.main = true")
    List<CustomerAddress> findMainAddressesByCustomerIds(Collection<UUID> customerIds);
}
