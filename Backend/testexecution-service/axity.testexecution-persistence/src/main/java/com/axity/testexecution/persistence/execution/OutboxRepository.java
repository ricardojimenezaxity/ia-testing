package com.axity.testexecution.persistence.execution;
import com.axity.testexecution.model.execution.OutboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface OutboxRepository extends JpaRepository<OutboxEntity,UUID> {
  List<OutboxEntity> findTop20ByPublishedFalseOrderByCreatedAtAsc();
}
