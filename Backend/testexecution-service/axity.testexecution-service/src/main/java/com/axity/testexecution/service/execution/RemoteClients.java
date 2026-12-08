package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.model.execution.ExecutionEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

/** Fixed service destinations; redirects disabled, no URL is taken from a request or result. */
@Component
@org.springframework.context.annotation.Profile({"req005internal","req006authenticated"})
public class RemoteClients {
  private final RestClient management,evidence,node;
  private final ExecutionProperties properties;
  private final boolean requireNodeConfirmation;
  public RemoteClients(ExecutionProperties properties) {
    this.properties=properties;
    this.requireNodeConfirmation=false;
    management=client(properties.managementUrl()); evidence=client(properties.evidenceUrl()); node=client(properties.nodeUrl());
  }
  @org.springframework.beans.factory.annotation.Autowired
  public RemoteClients(ExecutionProperties properties, org.springframework.beans.factory.ObjectProvider<TechnicalTokens> tokens,
      org.springframework.core.env.Environment environment) {
    this.properties=properties;
    this.requireNodeConfirmation=environment.getProperty("req007.require-node-confirmation",Boolean.class,false);
    boolean authenticated=environment.matchesProfiles("req006authenticated");
    TechnicalTokens provider=authenticated ? tokens.getObject() : null;
    management=client(properties.managementUrl(),provider,environment.getProperty("req006.outbound.management-audience"));
    evidence=client(properties.evidenceUrl(),provider,environment.getProperty("req006.outbound.evidence-audience"));
    node=client(properties.nodeUrl());
  }
  private static RestClient client(String base, TechnicalTokens tokens, String audience) {
    var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    var factory=new JdkClientHttpRequestFactory(http); factory.setReadTimeout(Duration.ofSeconds(5));
    var builder=RestClient.builder().baseUrl(base).requestFactory(factory);
    if(tokens!=null) builder.requestInterceptor((request,body,execution)-> {
      request.getHeaders().setBearerAuth(tokens.token(audience));
      return execution.execute(request,body);
    });
    return builder.build();
  }
  private static RestClient client(String base) {
    var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    var factory=new JdkClientHttpRequestFactory(http); factory.setReadTimeout(Duration.ofSeconds(5));
    return RestClient.builder().baseUrl(base).requestFactory(factory).build();
  }
  public record CaseDto(UUID id,UUID applicationId,String instructions,String expectedText,int revision) { }
  public record EnvironmentDto(UUID id,UUID applicationId,String baseUrl,long lockVersion) { }
  public Map<String,Object> snapshot(UUID project,Request request) {
    String root="/api/v1/projects/"+project+"/applications/"+request.applicationId();
    try {
      var c=management.get().uri(root+"/cases/"+request.caseId()).retrieve().body(CaseDto.class);
      var e=management.get().uri(root+"/environments/"+request.environmentId()).retrieve().body(EnvironmentDto.class);
      if(c==null || e==null || !request.caseId().equals(c.id()) || !request.environmentId().equals(e.id())
          || !request.applicationId().equals(c.applicationId()) || !request.applicationId().equals(e.applicationId())
          || c.revision()<1 || e.lockVersion()<0 || c.instructions()==null || c.instructions().isBlank()
          || c.instructions().length()>8000 || c.expectedText()==null || c.expectedText().isBlank() || c.expectedText().length()>1000)
        throw new Failure(502,"MANAGEMENT_RESPONSE_INVALID");
      if(request.expectedCaseRevision()!=null && request.expectedCaseRevision()!=c.revision()) throw new Failure(409,"CASE_REVISION_CONFLICT");
      if(!properties.fixtureUrl().equals(e.baseUrl())) throw new Failure(422,"UNSUPPORTED_ENVIRONMENT");
      if(java.util.regex.Pattern.compile("(?:https?:|file:|javascript:|<script|api[_ -]?key|bearer\\s)",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(c.instructions()).find())
        throw new Failure(422,"UNSUPPORTED_CASE_INSTRUCTIONS");
      var result=new LinkedHashMap<String,Object>();
      result.put("projectId",project.toString()); result.put("applicationId",request.applicationId().toString());
      result.put("caseId",c.id().toString()); result.put("environmentId",e.id().toString());
      result.put("caseRevision",c.revision()); result.put("instructions",c.instructions()); result.put("expectedText",c.expectedText());
      result.put("baseUrl",e.baseUrl()); result.put("environmentVersion",e.lockVersion()); result.put("assertionMode",properties.assertionMode());
      return result;
    } catch(RestClientResponseException ex) {
      if(ex.getStatusCode().value()==404) throw new Failure(404,"MANAGEMENT_RESOURCE_NOT_FOUND");
      throw new Failure(502,"MANAGEMENT_UNAVAILABLE");
    } catch(org.springframework.web.client.RestClientException ex) { throw new Failure(502,"MANAGEMENT_UNAVAILABLE"); }
  }
  public UUID instance() {
    var h=node.get().uri("/internal/v1/health").retrieve().body(Map.class);
    if(h==null || !"MOCK".equals(h.get("mode"))) throw new Failure(502,"NODE_MODE_INVALID");
    if(requireNodeConfirmation && (!(h.get("capabilities") instanceof List<?> capabilities)
        || !capabilities.containsAll(List.of("dispatch-deadline","cancellation-confirmation"))))
      throw new Failure(502,"NODE_CAPABILITIES_REQUIRED");
    return UUID.fromString(Objects.toString(h.get("instanceId"),""));
  }
  public void start(ExecutionEntity e) {
    var expected=Map.of("kind","semanticTextEquals","target",Map.of("role","status","occurrence","unique"),"value",e.getSnapshot().get("expectedText"));
    var testCase=Map.of("schemaVersion",1,"executionId",e.getId(),"caseId",e.getCaseId(),"environmentId",e.getEnvironmentId(),
        "instructions",e.getSnapshot().get("instructions"),"expected",List.of(expected));
    var body=new LinkedHashMap<String,Object>(Map.of("schemaVersion",1,"projectId",e.getProjectId(),"attemptId",e.getAttemptId(),"instanceId",e.getNodeInstanceId(),
        "caseRevision",e.getSnapshot().get("caseRevision"),"case",testCase));
    if(requireNodeConfirmation) {
      var now=java.time.Instant.now();
      if(e.getLeaseUntil()==null || !e.getLeaseUntil().isAfter(now) || e.getLeaseUntil().isAfter(now.plusSeconds(30)))
        throw new Failure(502,"NODE_DISPATCH_DEADLINE_INVALID");
      body.put("dispatchDeadline",e.getLeaseUntil().toString());
    }
    node.post().uri("/internal/v1/executions/"+e.getId()).body(body).retrieve().toBodilessEntity();
  }
  @SuppressWarnings("unchecked")
  public Map<String,Object> poll(ExecutionEntity e,boolean cancel) {
    String path="/internal/v1/executions/"+e.getId()+(cancel?"/cancel":"")+"?attemptId="+e.getAttemptId();
    return (cancel ? node.post().uri(path).retrieve() : node.get().uri(path).retrieve()).body(Map.class);
  }
  public boolean evidenceMatches(ExecutionEntity e,Map<?,?> ref) {
    try {
      UUID id=UUID.fromString(Objects.toString(ref.get("id"),""));
      if(!e.getProjectId().toString().equals(ref.get("projectId")) || !e.getId().toString().equals(ref.get("executionId"))
          || !e.getCaseId().toString().equals(ref.get("caseId")) || !"AVAILABLE".equals(ref.get("state"))
          || !"image/png".equals(ref.get("mediaType")) || !(ref.get("sha256") instanceof String hash) || !hash.matches("[0-9a-f]{64}")
          || !(ref.get("sizeBytes") instanceof Number n) || n.longValue()<1 || n.longValue()>5242880) return false;
      var stored=evidence.get().uri("/api/v1/projects/"+e.getProjectId()+"/executions/"+e.getId()+"/evidences/"+id).retrieve().body(Map.class);
      if(stored==null) return false;
      for(String key:List.of("id","projectId","executionId","caseId","state","mediaType","sha256"))
        if(!Objects.equals(stored.get(key),ref.get(key))) return false;
      return stored.get("sizeBytes") instanceof Number size && size.longValue()==n.longValue();
    } catch(RuntimeException ex) { return false; }
  }
}
