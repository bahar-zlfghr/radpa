package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.AccessRole;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccessRoleRepository extends JpaRepository<AccessRole, String> {}
