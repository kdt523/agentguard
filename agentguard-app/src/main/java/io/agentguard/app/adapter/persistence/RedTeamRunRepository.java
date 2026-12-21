package io.agentguard.app.adapter.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data access to red-team runs. */
public interface RedTeamRunRepository extends JpaRepository<RedTeamRunEntity, UUID> {
  java.util.List<RedTeamRunEntity> findByStatusIn(java.util.Collection<String> statuses);
}
