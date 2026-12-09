package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.ImportGuard;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;

public interface ImportGuardRepository extends JpaRepository<ImportGuard, Integer> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select g from ImportGuard g where g.id=1")
  Optional<ImportGuard> lockImport();
}
