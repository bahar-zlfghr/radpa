package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.EvaluationRun;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationRepository extends JpaRepository<EvaluationRun, String> {
  List<EvaluationRun> findAllByOrderByCreatedAtDesc();
}
