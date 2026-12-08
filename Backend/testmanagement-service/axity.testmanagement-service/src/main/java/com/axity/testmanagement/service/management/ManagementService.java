package com.axity.testmanagement.service.management;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.axity.testmanagement.commons.management.*;
import com.axity.testmanagement.commons.management.Definition.Kind;
import com.axity.testmanagement.commons.management.ManagementViews.*;
import com.axity.testmanagement.model.management.*;
import com.axity.testmanagement.persistence.management.*;

/** Current-definition use cases. All ownership checks run inside the transaction. */
@Service
@Transactional(readOnly = true)
public class ManagementService {
  private final ProjectRepository projects;
  private final ApplicationRepository applications;
  private final EnvironmentRepository environments;
  private final TestCaseRepository cases;

  public ManagementService(ProjectRepository projects, ApplicationRepository applications,
                           EnvironmentRepository environments, TestCaseRepository cases) {
    this.projects = projects;
    this.applications = applications;
    this.environments = environments;
    this.cases = cases;
  }

  public void requireApplication(UUID projectId, UUID applicationId) {
    requireParents(Kind.CASE, projectId, applicationId);
  }

  public Object get(Kind kind, UUID projectId, UUID applicationId, UUID id) {
    return view(find(kind, projectId, applicationId, id));
  }

  public PageResult list(Kind kind, UUID projectId, UUID applicationId, int page, int size) {
    if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
      throw new ManagementFailure(400, "Invalid pagination; page >= 0 and size 1..100 required.");
    }
    requireParents(kind, projectId, applicationId);
    return list(repository(kind), kind, projectId, applicationId, page, size);
  }

  private <T extends ManagedResource> PageResult list(ManagementRepository<T> repository, Kind kind,
      UUID projectId, UUID applicationId, int page, int size) {
    Specification<T> scope = (root, query, cb) -> switch (kind) {
      case PROJECT -> cb.conjunction();
      case APPLICATION -> cb.equal(root.get("projectId"), projectId);
      case ENVIRONMENT, CASE -> cb.equal(root.get("applicationId"), applicationId);
    };
    var result = repository.findAll(scope, PageRequest.of(page, size, Sort.by("code", "id")));
    return new PageResult(result.getContent().stream().map(this::view).toList(), page, size,
        result.getTotalElements(), result.getTotalPages());
  }

  @Transactional
  public Object create(Kind kind, UUID projectId, UUID applicationId, Definition definition) {
    definition.validate(kind);
    requireParents(kind, projectId, applicationId);
    ManagedResource resource = switch (kind) {
      case PROJECT -> new ProjectEntity();
      case APPLICATION -> {
        var application = new ApplicationEntity();
        application.setProjectId(projectId);
        yield application;
      }
      case ENVIRONMENT -> {
        var environment = new EnvironmentEntity();
        environment.setApplicationId(applicationId);
        yield environment;
      }
      case CASE -> newCase(applicationId, definition);
    };
    assign(resource, definition);
    persist(resource);
    return view(resource);
  }

  @Transactional
  public Object update(Kind kind, UUID projectId, UUID applicationId, UUID id,
                       Long lockVersion, Definition definition) {
    definition.validate(kind);
    var resource = find(kind, projectId, applicationId, id);
    checkVersion(resource, lockVersion);
    assign(resource, definition);
    if (resource instanceof TestCaseEntity testCase) {
      if (testCase.getRevision() == Integer.MAX_VALUE) throw new ManagementFailure(409, "Revision exhausted.");
      testCase.setRevision(testCase.getRevision() + 1);
    }
    // Flush before building the response so the returned optimistic version is current.
    repository(kind).flush();
    return view(resource);
  }

  @Transactional
  public void delete(Kind kind, UUID projectId, UUID applicationId, UUID id, Long lockVersion) {
    var resource = find(kind, projectId, applicationId, id);
    checkVersion(resource, lockVersion);
    switch (kind) {
      case PROJECT -> projects.delete((ProjectEntity) resource);
      case APPLICATION -> applications.delete((ApplicationEntity) resource);
      case ENVIRONMENT -> environments.delete((EnvironmentEntity) resource);
      case CASE -> cases.delete((TestCaseEntity) resource);
    }
    repository(kind).flush();
  }

  /** Separate proxied transaction: validated import is all-or-nothing, including flush failures. */
  @Transactional
  public ImportResult insertCases(UUID projectId, UUID applicationId, List<Definition> definitions) {
    requireApplication(projectId, applicationId);
    var entities = definitions.stream().map(d -> {
      d.validate(Kind.CASE);
      return newCase(applicationId, d);
    }).toList();
    cases.saveAll(entities);
    cases.flush();
    return new ImportResult(entities.size(), entities.stream().map(ManagedResource::getId).toList());
  }

  public List<String> existingCodes(UUID projectId, UUID applicationId, List<String> codes) {
    requireApplication(projectId, applicationId);
    return cases.existingCodes(applicationId, codes);
  }

  private void checkVersion(ManagedResource resource, Long expected) {
    if (expected == null || expected < 0) throw new ManagementFailure(400, "Nonnegative lockVersion is required.");
    if (!Objects.equals(resource.getLockVersion(), expected)) throw new ManagementFailure(409, "Resource version conflict.");
  }

  private ManagedResource find(Kind kind, UUID projectId, UUID applicationId, UUID id) {
    requireParents(kind, projectId, applicationId);
    var resource = repository(kind).findById(id).orElseThrow(ManagementService::notFound);
    if (resource instanceof ApplicationEntity app && !app.getProjectId().equals(projectId)
        || resource instanceof EnvironmentEntity env && !env.getApplicationId().equals(applicationId)
        || resource instanceof TestCaseEntity tc && !tc.getApplicationId().equals(applicationId)) throw notFound();
    return resource;
  }

  private void requireParents(Kind kind, UUID projectId, UUID applicationId) {
    if (kind == Kind.PROJECT) return;
    if (projectId == null || !projects.existsById(projectId)) throw notFound();
    if (kind != Kind.APPLICATION) {
      var application = applications.findById(applicationId).orElseThrow(ManagementService::notFound);
      if (!application.getProjectId().equals(projectId)) throw notFound();
    }
  }

  private ManagementRepository<? extends ManagedResource> repository(Kind kind) {
    return switch (kind) {
      case PROJECT -> projects;
      case APPLICATION -> applications;
      case ENVIRONMENT -> environments;
      case CASE -> cases;
    };
  }

  private void persist(ManagedResource resource) {
    switch (resource) {
      case ProjectEntity project -> projects.saveAndFlush(project);
      case ApplicationEntity application -> applications.saveAndFlush(application);
      case EnvironmentEntity environment -> environments.saveAndFlush(environment);
      case TestCaseEntity testCase -> cases.saveAndFlush(testCase);
      default -> throw new IllegalArgumentException("Unsupported resource");
    }
  }

  private static TestCaseEntity newCase(UUID applicationId, Definition definition) {
    var testCase = new TestCaseEntity();
    testCase.setApplicationId(applicationId);
    assign(testCase, definition);
    return testCase;
  }

  private static void assign(ManagedResource resource, Definition definition) {
    resource.setCode(definition.code());
    switch (resource) {
      case ProjectEntity project -> project.setName(definition.name());
      case ApplicationEntity application -> application.setName(definition.name());
      case EnvironmentEntity environment -> {
        environment.setName(definition.name());
        environment.setBaseUrl(definition.baseUrl());
      }
      case TestCaseEntity testCase -> {
        testCase.setTitle(definition.title());
        testCase.setInstructions(definition.instructions());
        testCase.setExpectedText(definition.expectedText());
      }
      default -> throw new IllegalArgumentException("Unsupported resource");
    }
  }

  private Object view(ManagedResource resource) {
    return switch (resource) {
      case ProjectEntity p -> new Project(p.getId(), p.getCode(), p.getName(), p.getLockVersion(), p.getCreatedAt());
      case ApplicationEntity a -> new Application(a.getId(), a.getProjectId(), a.getCode(), a.getName(), a.getLockVersion(), a.getCreatedAt());
      case EnvironmentEntity e -> new Environment(e.getId(), e.getApplicationId(), e.getCode(), e.getName(), e.getBaseUrl(), e.getLockVersion(), e.getCreatedAt());
      case TestCaseEntity c -> new TestCase(c.getId(), c.getApplicationId(), c.getCode(), c.getTitle(), c.getInstructions(), c.getExpectedText(), c.getRevision(), c.getLockVersion(), c.getCreatedAt());
      default -> throw new IllegalArgumentException("Unsupported resource");
    };
  }

  private static ManagementFailure notFound() { return new ManagementFailure(404, "Resource not found in the requested hierarchy."); }
}
