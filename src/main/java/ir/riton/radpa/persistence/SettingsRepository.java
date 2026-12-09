package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.Settings;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface SettingsRepository extends JpaRepository<Settings, Integer> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from Settings s where s.id=1")
  Optional<Settings> lockSettings();
}
