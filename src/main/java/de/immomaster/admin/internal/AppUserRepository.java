package de.immomaster.admin.internal;

import de.immomaster.common.security.Role;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence for {@link AppUser}. */
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

  Optional<AppUser> findByLogin(String login);

  boolean existsByRole(Role role);
}
