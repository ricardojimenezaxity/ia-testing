package com.axity.testevidence.api.v1;

import com.axity.testevidence.commons.evidence.EvidenceView;
import com.axity.testevidence.facade.evidence.EvidenceFacade;
import java.io.IOException;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Profile({"req004","req005integration","req006authenticated"})
@RestController
@RequestMapping("/api/v1/projects/{projectId}/executions/{executionId}/evidences")
public class EvidenceController {
  private final EvidenceFacade facade;
  public EvidenceController(EvidenceFacade facade) { this.facade=facade; }
  @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<EvidenceView> receive(@PathVariable UUID projectId,@PathVariable String executionId,
      @RequestHeader("Idempotency-Key") String key,@RequestPart("file") MultipartFile file,
      @RequestParam(required=false) String caseId) throws IOException {
    try(var input=file.getInputStream()) {
      var receipt=facade.receive(projectId,executionId,caseId,key,file.getContentType(),input);
      return ResponseEntity.status(receipt.created()?201:200).body(receipt.evidence());
    }
  }
  @GetMapping public EvidenceView.Listing list(@PathVariable UUID projectId,@PathVariable String executionId,
      @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
      @RequestParam(required=false) String caseId) { return facade.list(projectId,executionId,caseId,page,size); }
  @GetMapping("/{evidenceId}") public EvidenceView get(@PathVariable UUID projectId,@PathVariable String executionId,
      @PathVariable UUID evidenceId) { return facade.get(projectId,executionId,evidenceId); }
  @GetMapping("/{evidenceId}/content") public ResponseEntity<byte[]> download(@PathVariable UUID projectId,
      @PathVariable String executionId,@PathVariable UUID evidenceId) throws IOException {
    var content=facade.download(projectId,executionId,evidenceId);
    return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).contentLength(content.bytes().length)
        .header("X-Content-Type-Options","nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+content.id()+".png\"")
        .body(content.bytes());
  }
}
