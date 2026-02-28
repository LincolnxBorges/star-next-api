package br.com.starprotecaoai.starprotecaoapi.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
}
