package edu.rutmiit.reservation.service.repository;

import edu.rutmiit.reservation.service.model.AppUserEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUserEntity, Long> {
    Optional<AppUserEntity> findByUsername(String username);
    Optional<AppUserEntity> findByOidcSubject(java.util.UUID subject);
}
