package com.axity.testexecution.api.req005;
import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.facade.execution.ExecutionFacade;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.UUID;

@RestController @Profile({"req005internal","req006authenticated"}) @RequestMapping("/api/v1/projects/{projectId}/executions")
public class ExecutionController {
  private final ExecutionFacade facade;
  public ExecutionController(ExecutionFacade facade) { this.facade=facade; }
  @PostMapping public ResponseEntity<View> accept(@PathVariable UUID projectId,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Request request) {
    var accepted=facade.accept(projectId,key,request);
    return ResponseEntity.status(accepted.created()?202:200).location(URI.create("/api/v1/projects/"+projectId+"/executions/"+accepted.execution().id())).body(accepted.execution());
  }
  @GetMapping public PageResult list(@PathVariable UUID projectId,@RequestParam(required=false) Status status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return facade.list(projectId,status,page,size); }
  @GetMapping("/{executionId}") public View get(@PathVariable UUID projectId,@PathVariable UUID executionId) { return facade.get(projectId,executionId); }
  @GetMapping("/{executionId}/history") public PageResult history(@PathVariable UUID projectId,@PathVariable UUID executionId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return facade.history(projectId,executionId,page,size); }
  @PostMapping("/{executionId}/cancel") public ResponseEntity<View> cancel(@PathVariable UUID projectId,@PathVariable UUID executionId) {
    var result=facade.cancel(projectId,executionId); return ResponseEntity.status(result.status().terminal()?200:202).body(result);
  }
}
