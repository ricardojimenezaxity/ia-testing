package com.axity.testexecution.persistence.execution;
import com.axity.testexecution.model.execution.HistoryEntity;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface HistoryRepository extends JpaRepository<HistoryEntity,UUID> {
  Page<HistoryEntity> findByExecutionIdOrderBySequenceAsc(UUID executionId,Pageable pageable);
}
