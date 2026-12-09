package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.RadpaRole;
import ir.riton.radpa.domain.UserAccount;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccount, String> {
  long countByRole(RadpaRole role);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select user from UserAccount user where user.role = :role")
  java.util.List<UserAccount> findAllByRoleForUpdate(@Param("role") RadpaRole role);

  Optional<UserAccount> findFirstByOrderByUsernameAsc();
}
