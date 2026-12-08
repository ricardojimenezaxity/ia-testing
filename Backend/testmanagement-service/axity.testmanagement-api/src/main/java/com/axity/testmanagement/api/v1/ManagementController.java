package com.axity.testmanagement.api.v1;

import java.io.IOException;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.axity.testmanagement.commons.management.Definition;
import com.axity.testmanagement.commons.management.Definition.Kind;
import com.axity.testmanagement.commons.management.ManagementViews.*;
import com.axity.testmanagement.facade.management.ManagementFacade;

/** Local-only HTTP adapter; intentionally outside the legacy aspect pointcut. */
@RestController
@Profile({"req003","req005integration","req006authenticated"})
@RequestMapping("/api/v1")
public class ManagementController {
  private static final String PROJECT = "/projects/{projectId}";
  private static final String APPLICATIONS = PROJECT + "/applications";
  private static final String APPLICATION = APPLICATIONS + "/{applicationId}";
  private static final String ENVIRONMENTS = APPLICATION + "/environments";
  private static final String CASES = APPLICATION + "/cases";
  private final ManagementFacade facade;

  public ManagementController(ManagementFacade facade) { this.facade = facade; }

  public record NamedInput(String code, String name, Long lockVersion) {
    Definition definition() { return new Definition(code, name, null, null, null, null); }
  }
  public record EnvironmentInput(String code, String name, String baseUrl, Long lockVersion) {
    Definition definition() { return new Definition(code, name, baseUrl, null, null, null); }
  }
  public record CaseInput(String code, String title, String instructions, String expectedText, Long lockVersion) {
    Definition definition() { return new Definition(code, null, null, title, instructions, expectedText); }
  }

  @GetMapping("/projects")
  public PageResult listProjects(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
    return facade.list(Kind.PROJECT, null, null, page, size);
  }
  @PostMapping("/projects") @ResponseStatus(HttpStatus.CREATED)
  public Object createProject(@RequestBody NamedInput input) { return facade.create(Kind.PROJECT, null, null, input.definition()); }
  @GetMapping(PROJECT)
  public Object getProject(@PathVariable UUID projectId) { return facade.get(Kind.PROJECT, null, null, projectId); }
  @PutMapping(PROJECT)
  public Object updateProject(@PathVariable UUID projectId, @RequestBody NamedInput input) {
    return facade.update(Kind.PROJECT, null, null, projectId, input.lockVersion(), input.definition());
  }
  @DeleteMapping(PROJECT) @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteProject(@PathVariable UUID projectId, @RequestParam Long lockVersion) {
    facade.delete(Kind.PROJECT, null, null, projectId, lockVersion);
  }

  @GetMapping(APPLICATIONS)
  public PageResult listApplications(@PathVariable UUID projectId, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
    return facade.list(Kind.APPLICATION, projectId, null, page, size);
  }
  @PostMapping(APPLICATIONS) @ResponseStatus(HttpStatus.CREATED)
  public Object createApplication(@PathVariable UUID projectId, @RequestBody NamedInput input) {
    return facade.create(Kind.APPLICATION, projectId, null, input.definition());
  }
  @GetMapping(APPLICATION)
  public Object getApplication(@PathVariable UUID projectId, @PathVariable UUID applicationId) {
    return facade.get(Kind.APPLICATION, projectId, null, applicationId);
  }
  @PutMapping(APPLICATION)
  public Object updateApplication(@PathVariable UUID projectId, @PathVariable UUID applicationId, @RequestBody NamedInput input) {
    return facade.update(Kind.APPLICATION, projectId, null, applicationId, input.lockVersion(), input.definition());
  }
  @DeleteMapping(APPLICATION) @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteApplication(@PathVariable UUID projectId, @PathVariable UUID applicationId, @RequestParam Long lockVersion) {
    facade.delete(Kind.APPLICATION, projectId, null, applicationId, lockVersion);
  }

  @GetMapping(ENVIRONMENTS)
  public PageResult listEnvironments(@PathVariable UUID projectId, @PathVariable UUID applicationId,
      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
    return facade.list(Kind.ENVIRONMENT, projectId, applicationId, page, size);
  }
  @PostMapping(ENVIRONMENTS) @ResponseStatus(HttpStatus.CREATED)
  public Object createEnvironment(@PathVariable UUID projectId, @PathVariable UUID applicationId, @RequestBody EnvironmentInput input) {
    return facade.create(Kind.ENVIRONMENT, projectId, applicationId, input.definition());
  }
  @GetMapping(ENVIRONMENTS + "/{environmentId}")
  public Object getEnvironment(@PathVariable UUID projectId, @PathVariable UUID applicationId, @PathVariable UUID environmentId) {
    return facade.get(Kind.ENVIRONMENT, projectId, applicationId, environmentId);
  }
  @PutMapping(ENVIRONMENTS + "/{environmentId}")
  public Object updateEnvironment(@PathVariable UUID projectId, @PathVariable UUID applicationId, @PathVariable UUID environmentId,
      @RequestBody EnvironmentInput input) {
    return facade.update(Kind.ENVIRONMENT, projectId, applicationId, environmentId, input.lockVersion(), input.definition());
  }
  @DeleteMapping(ENVIRONMENTS + "/{environmentId}") @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteEnvironment(@PathVariable UUID projectId, @PathVariable UUID applicationId, @PathVariable UUID environmentId,
      @RequestParam Long lockVersion) { facade.delete(Kind.ENVIRONMENT, projectId, applicationId, environmentId, lockVersion); }

  @GetMapping(CASES)
  public PageResult listCases(@PathVariable UUID projectId, @PathVariable UUID applicationId,
      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
    return facade.list(Kind.CASE, projectId, applicationId, page, size);
  }
  @PostMapping(CASES) @ResponseStatus(HttpStatus.CREATED)
  public Object createCase(@PathVariable UUID projectId, @PathVariable UUID applicationId, @RequestBody CaseInput input) {
    return facade.create(Kind.CASE, projectId, applicationId, input.definition());
  }
  @GetMapping(CASES + "/{caseId}")
  public Object getCase(@PathVariable UUID projectId, @PathVariable UUID applicationId, @PathVariable UUID caseId) {
    return facade.get(Kind.CASE, projectId, applicationId, caseId);
  }
  @PutMapping(CASES + "/{caseId}")
  public Object updateCase(@PathVariable UUID projectId, @PathVariable UUID applicationId, @PathVariable UUID caseId, @RequestBody CaseInput input) {
    return facade.update(Kind.CASE, projectId, applicationId, caseId, input.lockVersion(), input.definition());
  }
  @DeleteMapping(CASES + "/{caseId}") @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteCase(@PathVariable UUID projectId, @PathVariable UUID applicationId, @PathVariable UUID caseId, @RequestParam Long lockVersion) {
    facade.delete(Kind.CASE, projectId, applicationId, caseId, lockVersion);
  }

  @PostMapping(value = CASES + "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  public ImportResult importCases(@PathVariable UUID projectId, @PathVariable UUID applicationId, @RequestPart MultipartFile file) throws IOException {
    try (var input = file.getInputStream()) { return facade.importCases(projectId, applicationId, input); }
  }

  @GetMapping("/case-import-template")
  public ResponseEntity<byte[]> downloadCaseTemplate() throws IOException {
    return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=case-import-template.xlsx").body(facade.template());
  }
}
