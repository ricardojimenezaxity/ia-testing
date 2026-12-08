package com.axity.testmanagement.facade.management;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.UUID;
import org.springframework.stereotype.Component;
import com.axity.testmanagement.commons.management.*;
import com.axity.testmanagement.commons.management.Definition.Kind;
import com.axity.testmanagement.commons.management.ManagementViews.*;
import com.axity.testmanagement.service.management.*;

@Component
public class ManagementFacade {
  private final ManagementService service;
  private final CaseWorkbook workbook;

  public ManagementFacade(ManagementService service, CaseWorkbook workbook) {
    this.service = service;
    this.workbook = workbook;
  }
  public Object get(Kind kind, UUID project, UUID application, UUID id) { return service.get(kind, project, application, id); }
  public PageResult list(Kind kind, UUID project, UUID application, int page, int size) { return service.list(kind, project, application, page, size); }
  public Object create(Kind kind, UUID project, UUID application, Definition definition) { return service.create(kind, project, application, definition); }
  public Object update(Kind kind, UUID project, UUID application, UUID id, Long version, Definition definition) { return service.update(kind, project, application, id, version, definition); }
  public void delete(Kind kind, UUID project, UUID application, UUID id, Long version) { service.delete(kind, project, application, id, version); }
  public byte[] template() throws IOException { return workbook.template(); }

  public ImportResult importCases(UUID project, UUID application, InputStream file) throws IOException {
    service.requireApplication(project, application);
    var rows = workbook.read(file);
    var existing = new HashSet<>(service.existingCodes(project, application, rows.stream().map(r -> r.definition().code()).toList()));
    var errors = rows.stream().filter(r -> existing.contains(r.definition().code()))
        .limit(CaseWorkbook.MAX_ERRORS)
        .map(r -> CaseWorkbook.error(r.row(), "caseCode", "DUPLICATE", "Code already exists in this application.")).toList();
    if (!errors.isEmpty()) throw CaseWorkbook.invalid(errors);
    // The service bean proxy owns transaction completion; DB conflicts escape to HTTP advice.
    return service.insertCases(project, application, rows.stream().map(CaseWorkbook.CaseRow::definition).toList());
  }
}
