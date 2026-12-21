package io.agentguard.app.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link DriftEventEntity}. */
public interface DriftEventRepository extends JpaRepository<DriftEventEntity, UUID> {

  List<DriftEventEntity> findByServerKeyOrderByDetectedAtDescToolNameAsc(String serverKey);

  Optional<DriftEventEntity> findFirstByServerKeyAndToolNameAndCheckIdOrderByDetectedAtDesc(
      String serverKey, String toolName, String checkId);
}
