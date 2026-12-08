package com.axity.testexecution.facade.execution;
import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.service.execution.ExecutionService;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import java.util.UUID;
@Component @Profile({"req005internal","req006authenticated"})
public class ExecutionFacade {
  private final ExecutionService service;
  public ExecutionFacade(ExecutionService service) { this.service=service; }
  public Accepted accept(UUID p,String key,Request r) { return service.accept(p,key,r); }
  public View get(UUID p,UUID id) { return service.get(p,id); }
  public View cancel(UUID p,UUID id) { return service.cancel(p,id); }
  public PageResult list(UUID p,Status status,int page,int size) { return service.list(p,status,page,size); }
  public PageResult history(UUID p,UUID id,int page,int size) { return service.history(p,id,page,size); }
}
