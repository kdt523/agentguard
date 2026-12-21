package io.agentguard.app.adapter.persistence;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Spring Data repository for {@link FindingEntity}; filters are optional (null = any). */
public interface FindingRepository extends JpaRepository<FindingEntity, UUID> {

  @Query(
      "select f from FindingEntity f where f.scanId = :scanId"
          + " and (:severity is null or f.severity = :severity)"
          + " and (:checkId is null or f.checkId = :checkId)")
  Page<FindingEntity> search(UUID scanId, String severity, String checkId, Pageable page);
}
