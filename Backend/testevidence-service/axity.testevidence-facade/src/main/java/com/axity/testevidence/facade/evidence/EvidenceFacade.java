package com.axity.testevidence.facade.evidence;

import com.axity.testevidence.commons.evidence.EvidenceView;
import com.axity.testevidence.service.evidence.EvidenceService;
import java.io.*;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
@org.springframework.context.annotation.Profile({"req004","req005integration","req006authenticated"})
public class EvidenceFacade {
  private final EvidenceService service;
  public EvidenceFacade(EvidenceService service) { this.service=service; }
  public EvidenceView.Receipt receive(UUID project,String execution,String caseId,String key,String media,InputStream input) throws IOException {
    return service.receive(project,execution,caseId,key,media,input);
  }
  public EvidenceView.Listing list(UUID project,String execution,String caseId,int page,int size) { return service.list(project,execution,caseId,page,size); }
  public EvidenceView get(UUID project,String execution,UUID id) { return service.get(project,execution,id); }
  public EvidenceView.Content download(UUID project,String execution,UUID id) throws IOException { return service.download(project,execution,id); }
}
