package com.axity.testexecution.persistence.execution;

import com.axity.testexecution.model.execution.ExecutionEntity;
import com.axity.testexecution.commons.execution.ExecutionTypes.Status;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;

public interface ExecutionRepository extends JpaRepository<ExecutionEntity,UUID> {
  Optional<ExecutionEntity> findByProjectIdAndRequestKey(UUID projectId,String requestKey);
  Optional<ExecutionEntity> findByIdAndProjectId(UUID id,UUID projectId);
  Page<ExecutionEntity> findByProjectId(UUID projectId,Pageable pageable);
  Page<ExecutionEntity> findByProjectIdAndStatus(UUID projectId,Status status,Pageable pageable);
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select e from ExecutionEntity e where e.id=:id")
  Optional<ExecutionEntity> locked(@Param("id") UUID id);
  // A PostgreSQL transaction advisory lock serializes the initial single-job lane across replicas.
  @Query(value="select id from execution.execution where (status='QUEUED' and ready=true) or status in ('RUNNING','CANCEL_REQUESTED') order by case when status='QUEUED' then 1 else 0 end, created_at,id limit 1",nativeQuery=true)
  List<UUID> candidate();
}
