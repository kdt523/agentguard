package io.agentguard.app.adapter.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data access to red-team case runs. */
public interface RedTeamCaseRepository extends JpaRepository<RedTeamCaseEntity, UUID> {
  List<RedTeamCaseEntity> findByRunIdOrderByCreatedAtAscIdAsc(UUID runId);
}
