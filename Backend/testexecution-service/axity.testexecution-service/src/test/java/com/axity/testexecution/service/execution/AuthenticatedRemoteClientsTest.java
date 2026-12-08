package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.Request;
import com.axity.testexecution.model.execution.ExecutionEntity;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class AuthenticatedRemoteClientsTest {
  @TempDir Path directory;
  List<HttpServer> servers=new ArrayList<>();
  String serve(com.sun.net.httpserver.HttpHandler handler) throws Exception {
    var s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0); s.createContext("/",handler); s.start(); servers.add(s);
    return "http://127.0.0.1:"+s.getAddress().getPort();
  }
  static void json(com.sun.net.httpserver.HttpExchange x,String value) throws java.io.IOException {
    byte[] bytes=value.getBytes(java.nio.charset.StandardCharsets.UTF_8); x.getResponseHeaders().set("Content-Type","application/json");
    x.sendResponseHeaders(200,bytes.length); try(var out=x.getResponseBody()){out.write(bytes);}
  }
  @AfterEach void close(){servers.forEach(s->s.stop(0));}
  RemoteClients strictRemote(String node) {
    return new RemoteClients(new ExecutionProperties(true,node,node,node,"http://test-fixture:8080","semanticTextEquals"),
        new DefaultListableBeanFactory().getBeanProvider(TechnicalTokens.class),
        new MockEnvironment().withProperty("req007.require-node-confirmation","true"));
  }
  @Test void req007RequiresCapabilitiesBeforeDispatch() throws Exception {
    UUID instance=UUID.randomUUID();
    String old=serve(x->json(x,"{\"instanceId\":\""+instance+"\",\"mode\":\"MOCK\"}"));
    assertThrows(com.axity.testexecution.commons.execution.ExecutionTypes.Failure.class,()->strictRemote(old).instance());
    String supported=serve(x->json(x,"{\"instanceId\":\""+instance+"\",\"mode\":\"MOCK\",\"capabilities\":[\"dispatch-deadline\",\"cancellation-confirmation\"]}"));
    assertEquals(instance,strictRemote(supported).instance());
  }
  @Test void req007SendsExactLeaseDeadlineAndRejectsExpiredOrUnboundedAdmission() throws Exception {
    var posts=new AtomicInteger(); var payload=new java.util.concurrent.atomic.AtomicReference<String>();
    String node=serve(x->{posts.incrementAndGet();payload.set(new String(x.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));json(x,"{}");});
    var e=new ExecutionEntity(); e.setId(UUID.randomUUID());e.setProjectId(UUID.randomUUID());e.setAttemptId(UUID.randomUUID());
    e.setCaseId(UUID.randomUUID());e.setEnvironmentId(UUID.randomUUID());e.setNodeInstanceId(UUID.randomUUID());
    e.setSnapshot(Map.of("instructions","Saluda","expectedText","Hola","caseRevision",1));
    var deadline=Instant.now().plusSeconds(20); e.setLeaseUntil(deadline);
    strictRemote(node).start(e);
    var json=new com.google.gson.Gson().fromJson(payload.get(),Map.class);
    assertEquals(deadline.toString(),json.get("dispatchDeadline")); assertEquals(1,posts.get());
    for(Instant invalid:List.of(Instant.now().minusSeconds(1),Instant.now().plusSeconds(60))) {
      e.setLeaseUntil(invalid);
      assertThrows(com.axity.testexecution.commons.execution.ExecutionTypes.Failure.class,()->strictRemote(node).start(e));
    }
    e.setLeaseUntil(null);
    assertThrows(com.axity.testexecution.commons.execution.ExecutionTypes.Failure.class,()->strictRemote(node).start(e));
    assertEquals(1,posts.get());
  }
  @Test void dedicatedTechnicalClientsNeverForwardUserTokenToManagementEvidenceOrNode() throws Exception {
    UUID project=UUID.randomUUID(),app=UUID.randomUUID(),caseId=UUID.randomUUID(),envId=UUID.randomUUID(),executionId=UUID.randomUUID(),evidenceId=UUID.randomUUID();
    var requests=new AtomicInteger();
    String tokenUrl=serve(x->{
      String form=new String(x.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(form.contains("grant_type=client_credentials")); assertNull(x.getRequestHeaders().getFirst("Authorization"));
      String token=form.contains("audience=management-test")?"management-technical-test":"evidence-technical-test";
      json(x,"{\"access_token\":\""+token+"\",\"token_type\":\"Bearer\",\"expires_in\":120}");
    });
    Path secret=directory.resolve("generated-secret"); Files.writeString(secret,UUID.randomUUID().toString());
    var tokens=new TechnicalTokens(tokenUrl,"execution-test",secret,Set.of("management-test","evidence-test"),true,(t,a)->Instant.now().plusSeconds(120));
    String management=serve(x->{
      assertEquals("Bearer management-technical-test",x.getRequestHeaders().getFirst("Authorization")); requests.incrementAndGet();
      if(x.getRequestURI().getPath().endsWith(caseId.toString()))
        json(x,"{\"id\":\""+caseId+"\",\"applicationId\":\""+app+"\",\"instructions\":\"Saluda a Ana\",\"expectedText\":\"Hola\",\"revision\":1}");
      else json(x,"{\"id\":\""+envId+"\",\"applicationId\":\""+app+"\",\"baseUrl\":\"http://test-fixture:8080\",\"lockVersion\":0}");
    });
    String hash="a".repeat(64);
    String refJson="{\"id\":\""+evidenceId+"\",\"projectId\":\""+project+"\",\"executionId\":\""+executionId+"\",\"caseId\":\""+caseId+"\",\"state\":\"AVAILABLE\",\"mediaType\":\"image/png\",\"sha256\":\""+hash+"\",\"sizeBytes\":1}";
    String evidence=serve(x->{assertEquals("Bearer evidence-technical-test",x.getRequestHeaders().getFirst("Authorization"));requests.incrementAndGet();json(x,refJson);});
    UUID instance=UUID.randomUUID();
    String node=serve(x->{assertNull(x.getRequestHeaders().getFirst("Authorization"));requests.incrementAndGet();json(x,"{\"instanceId\":\""+instance+"\",\"mode\":\"MOCK\"}");});
    var factory=new DefaultListableBeanFactory(); factory.registerSingleton("tokens",tokens);
    var environment=new MockEnvironment().withProperty("req006.outbound.management-audience","management-test").withProperty("req006.outbound.evidence-audience","evidence-test");
    environment.setActiveProfiles("req006authenticated");
    var remote=new RemoteClients(new ExecutionProperties(true,management,evidence,node,"http://test-fixture:8080","semanticTextEquals"),factory.getBeanProvider(TechnicalTokens.class),environment);
    remote.snapshot(project,new Request(app,caseId,envId,null)); assertEquals(instance,remote.instance());
    var entity=new ExecutionEntity(); entity.setId(executionId); entity.setProjectId(project); entity.setCaseId(caseId);
    assertTrue(remote.evidenceMatches(entity,Map.of("id",evidenceId.toString(),"projectId",project.toString(),"executionId",executionId.toString(),
        "caseId",caseId.toString(),"state","AVAILABLE","mediaType","image/png","sha256",hash,"sizeBytes",1)));
    assertEquals(4,requests.get());
  }
}
