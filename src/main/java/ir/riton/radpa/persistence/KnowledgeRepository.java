package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.Knowledge;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeRepository extends JpaRepository<Knowledge, String> {
  List<Knowledge> findAllByOrderByCreatedAtDesc();

  @org.springframework.data.jpa.repository.Query(
      "select k.sourceKey from Knowledge k where k.sourceKey is not null")
  List<String> findSourceKeys();
}
