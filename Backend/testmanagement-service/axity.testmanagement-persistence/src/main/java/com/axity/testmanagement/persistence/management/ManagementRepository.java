package com.axity.testmanagement.persistence.management;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;
import com.axity.testmanagement.model.management.ManagedResource;

@NoRepositoryBean
public interface ManagementRepository<T extends ManagedResource> extends JpaRepository<T, UUID>, JpaSpecificationExecutor<T> { }
