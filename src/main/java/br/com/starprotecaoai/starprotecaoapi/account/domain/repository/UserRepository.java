package br.com.starprotecaoai.starprotecaoapi.account.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
}
