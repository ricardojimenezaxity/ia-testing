package com.axity.testmanagement.persistence.management;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.axity.testmanagement.model.management.TestCaseEntity;
public interface TestCaseRepository extends ManagementRepository<TestCaseEntity> {
  @Query("select c.code from TestCaseEntity c where c.applicationId = :applicationId and c.code in :codes")
  List<String> existingCodes(@Param("applicationId") UUID applicationId, @Param("codes") Collection<String> codes);
}
