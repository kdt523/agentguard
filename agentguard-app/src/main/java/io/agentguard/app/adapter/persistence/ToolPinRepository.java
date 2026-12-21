package io.agentguard.app.adapter.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Spring Data repository for {@link ToolPinEntity}. */
public interface ToolPinRepository extends JpaRepository<ToolPinEntity, UUID> {

  List<ToolPinEntity> findByServerKeyOrderByToolName(String serverKey);

  /** Bulk delete, executed immediately so re-inserting the same (server, tool) cannot collide. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from ToolPinEntity p where p.serverKey = :serverKey")
  int deleteAllForServer(String serverKey);

  @Query("select distinct p.serverKey from ToolPinEntity p order by p.serverKey")
  List<String> findPinnedServerKeys();
}
