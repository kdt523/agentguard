package io.agentguard.app.adapter.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link FlowEntity}. */
public interface FlowRepository extends JpaRepository<FlowEntity, UUID> {}
