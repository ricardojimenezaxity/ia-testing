package com.axity.testexecution.api.req005;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.service.execution.*;
import com.axity.testexecution.model.execution.*;
import com.axity.testexecution.persistence.execution.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import com.google.gson.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** PostgreSQL 18 migrated only by approved Liquibase; real embedded Kafka, mock HTTP dependency boundary. */
@SpringBootTest(classes=Req005Application.class,properties={
    "spring.config.location=classpath:/application-req005internal.properties",
    "req005.integration-enabled=true","req005.management-url=http://management:9090","req005.evidence-url=http://evidence:9091",
    "req005.node-url=http://aiagent:3000","req005.fixture-url=http://test-fixture:8080",
    "req005.worker-initial-delay-ms=3600000","req005.outbox-initial-delay-ms=3600000",
    "spring.kafka.admin.fail-fast=true"})
@ActiveProfiles("req005internal") @AutoConfigureMockMvc
@EmbeddedKafka(partitions=1,topics={"qa.execution.requested.v1","qa.execution.invalid.v1"},bootstrapServersProperty="spring.kafka.bootstrap-servers")
@EnabledIfEnvironmentVariable(named="REQ005_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:.*")
class ExecutionPostgresKafkaTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url",()->System.getenv("REQ005_TEST_DB_URL"));
    r.add("spring.datasource.username",()->System.getenv("REQ005_TEST_DB_USER"));
    r.add("spring.datasource.password",()->System.getenv("REQ005_TEST_DB_PASSWORD"));
  }
  @Autowired ExecutionService service;
  @Autowired ExecutionTransactions tx;
  @Autowired ExecutionRepository executions;
  @Autowired OutboxRepository outbox;
  @Autowired ExecutionKafka publisher;
  @Autowired KafkaTemplate<String,String> kafka;
  @Autowired EmbeddedKafkaBroker broker;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired MockMvc mvc;
  @MockitoBean RemoteClients remote;
  UUID project; Request request;
  @BeforeEach void setup() {
    reset(remote); project=UUID.randomUUID(); request=new Request(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1);
    when(remote.snapshot(project,request)).thenReturn(Map.of("caseRevision",1,"instructions","Saluda a Ana","expectedText","Hola, Ana.","baseUrl","http://test-fixture:8080"));
  }
  Accepted accept(String key) { return service.accept(project,key,request); }
  OutboxEntity event(UUID id) { return outbox.findAll().stream().filter(o->o.getExecutionId().equals(id)).findFirst().orElseThrow(); }
  void ready(UUID id) { var o=event(id); assertTrue(tx.ready(o.getId(),id,project)); }
  void expire(UUID id) { jdbc.update("update execution.execution set lease_until=now()-interval '1 second' where id=?",id); }
  @AfterEach void finishLane() {
    for(var e:executions.findAll()) if(!e.getStatus().terminal()) {
      if(e.getStatus()==Status.QUEUED) tx.cancel(e.getProjectId(),e.getId());
      else { expire(e.getId()); var owner=UUID.randomUUID(); var claim=tx.claim(owner); if(claim!=null) tx.update(claim.getId(),owner,claim.getFence(),Status.ERROR,Verdict.ERROR,"TEST_FINISHED",null,null); }
    }
  }
  @Test void durableAcceptanceHttpRepeatScopeAndHistory() throws Exception {
    var body=new Gson().toJson(request);
    var response=mvc.perform(post("/api/v1/projects/"+project+"/executions").header("Idempotency-Key","http").contentType("application/json").content(body))
        .andExpect(status().isAccepted()).andExpect(header().exists("Location")).andExpect(jsonPath("$.status").value("QUEUED")).andReturn();
    var id=UUID.fromString(JsonParser.parseString(response.getResponse().getContentAsString()).getAsJsonObject().get("id").getAsString());
    assertNotNull(event(id)); assertEquals(1,tx.history(project,id,0,20).totalElements());
    reset(remote);
    mvc.perform(post("/api/v1/projects/"+project+"/executions").header("Idempotency-Key","http").contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
    verifyNoInteractions(remote);
    mvc.perform(get("/api/v1/projects/"+UUID.randomUUID()+"/executions/"+id)).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/projects/"+project+"/executions").param("size","101")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/projects/"+project+"/executions/"+id+"/history")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].sequence").value(1));
    var changed=new Request(request.applicationId(),request.caseId(),request.environmentId(),2);
    mvc.perform(post("/api/v1/projects/"+project+"/executions").header("Idempotency-Key","http").contentType("application/json").content(new Gson().toJson(changed))).andExpect(status().isConflict());
  }
  @Test void transactionRollbackIncludesExecutionHistoryAndOutbox() {
    long before=executions.count(),historyBefore=jdbc.queryForObject("select count(*) from execution.history",Long.class),outboxBefore=outbox.count();
    var template=new TransactionTemplate(transactionManager);
    assertThrows(IllegalStateException.class,()->template.execute(s->{tx.create(project,"rollback",ExecutionService.hash(request),request,Map.of("caseRevision",1));throw new IllegalStateException("synthetic");}));
    assertEquals(before,executions.count()); assertEquals(historyBefore,jdbc.queryForObject("select count(*) from execution.history",Long.class)); assertEquals(outboxBefore,outbox.count());
  }
  @Test void delayedAndDuplicateMessagesCannotClaimCancelledQueue() throws Exception {
    var id=accept("cancel").execution().id(); assertEquals(Status.CANCELLED,tx.cancel(project,id).status());
    var o=event(id); var json=Map.of("schemaVersion",1,"eventId",o.getId(),"executionId",id,"projectId",project);
    kafka.send(ExecutionKafka.REQUESTED,id.toString(),new Gson().toJson(json)).get(10,TimeUnit.SECONDS);
    kafka.send(ExecutionKafka.REQUESTED,id.toString(),new Gson().toJson(json)).get(10,TimeUnit.SECONDS);
    await(()->executions.findById(id).orElseThrow().isReady());
    assertNull(tx.claim(UUID.randomUUID())); assertEquals(Status.CANCELLED,tx.get(project,id).status());
  }
  @Test void actualKafkaAckThenPublishedDuplicateOutboxHasSameEventAndDurableDedup() throws Exception {
    var id=accept("outbox").execution().id(); var o=event(id);
    publisher.publish(); await(()->executions.findById(id).orElseThrow().isReady()); assertTrue(outbox.findById(o.getId()).orElseThrow().isPublished());
    // Crash window after broker ACK and before local published marker: same event identity is replayed.
    jdbc.update("update execution.outbox set published=false,published_at=null where id=?",o.getId());
    publisher.publish(); assertEquals(o.getId(),event(id).getId());
    assertEquals(2,event(id).getAttempts()); assertTrue(executions.findById(id).orElseThrow().isReady());
    assertEquals(1,tx.history(project,id,0,20).totalElements());
  }
  @Test void invalidKafkaMessageTransferredToRealDltBeforeConsumerContinues() throws Exception {
    var props=KafkaTestUtils.consumerProps(broker.getBrokersAsString(),"invalid-test-"+UUID.randomUUID(),"false");
    props.put("auto.offset.reset","earliest");
    try(var consumer=new KafkaConsumer<String,String>(props,new StringDeserializer(),new StringDeserializer())) {
      consumer.subscribe(List.of(ExecutionKafka.INVALID));
      kafka.send(ExecutionKafka.REQUESTED,"bad","{\"secret\":\"synthetic-do-not-copy\"}").get(10,TimeUnit.SECONDS);
      var record=KafkaTestUtils.getSingleRecord(consumer,ExecutionKafka.INVALID,Duration.ofSeconds(20));
      assertTrue(record.value().contains("INVALID_EXECUTION_EVENT")); assertFalse(record.value().contains("synthetic-do-not-copy"));
    }
    var id=accept("after-invalid").execution().id(); publisher.publish(); await(()->executions.findById(id).orElseThrow().isReady());
  }
  @Test void ownershipFenceCancellationRaceAndTerminalCannotBeOverwritten() {
    var id=accept("fence").execution().id(); ready(id); var owner=UUID.randomUUID(); var first=tx.claim(owner); assertEquals(id,first.getId());
    assertNull(tx.claim(UUID.randomUUID())); expire(id); var nextOwner=UUID.randomUUID(); var second=tx.claim(nextOwner); assertTrue(second.getFence()>first.getFence());
    tx.update(id,owner,first.getFence(),Status.COMPLETED,Verdict.PASSED,null,null,null); assertEquals(Status.RUNNING,tx.get(project,id).status());
    assertEquals(Status.CANCEL_REQUESTED,tx.cancel(project,id).status());
    tx.update(id,nextOwner,second.getFence(),Status.RUNNING,null,null,Map.of("stage","RUNNING","sequence",1),null);
    assertEquals(Status.CANCEL_REQUESTED,tx.get(project,id).status());
    tx.update(id,nextOwner,second.getFence(),Status.COMPLETED,Verdict.FAILED,null,null,null);
    assertEquals(Status.COMPLETED,tx.cancel(project,id).status());
    tx.update(id,nextOwner,second.getFence(),Status.CANCELLED,null,null,null,null); assertEquals(Status.COMPLETED,tx.get(project,id).status());
  }
  @Test void restartReconcilesFixedAttemptAndChangedInstanceNeverRedispatches() {
    var id=accept("restart").execution().id(); ready(id); var owner=UUID.randomUUID(); var claim=tx.claim(owner); var instance=UUID.randomUUID();
    var dispatched=tx.dispatch(id,owner,claim.getFence(),instance); UUID attempt=dispatched.getAttemptId(); expire(id);
    when(remote.instance()).thenReturn(UUID.randomUUID()); new ExecutionWorker(tx,remote).tick();
    assertEquals(Status.ERROR,tx.get(project,id).status()); assertEquals("NODE_INSTANCE_CHANGED",tx.get(project,id).errorCode());
    assertEquals(attempt,executions.findById(id).orElseThrow().getAttemptId()); verify(remote,never()).start(any());
  }
  @Test void restartBeforeDispatchClaimsDurablyAndDispatchesOnlyOnce() {
    var id=accept("restart-before-dispatch").execution().id(); ready(id);
    var firstOwner=UUID.randomUUID(); var first=tx.claim(firstOwner); expire(id);
    var instance=UUID.randomUUID(); when(remote.instance()).thenReturn(instance);
    new ExecutionWorker(tx,remote).tick();
    var stored=executions.findById(id).orElseThrow();
    assertTrue(stored.isDispatched()); assertEquals(instance,stored.getNodeInstanceId());
    assertTrue(stored.getFence()>first.getFence());
    assertNull(tx.dispatch(id,firstOwner,first.getFence(),instance));
    verify(remote,times(1)).start(argThat(e->e.getId().equals(id) && e.isDispatched()));
  }
  @Test void durablePreflightRejectsExpiredStaleAndCancelledOwnersWithoutExtendingLease() {
    var id=accept("dispatch-preflight").execution().id(); ready(id);
    var owner=UUID.randomUUID(); var claim=tx.claim(owner); var instance=UUID.randomUUID();
    var dispatched=tx.dispatch(id,owner,claim.getFence(),instance);
    assertEquals(dispatched.getLeaseUntil(),tx.beforeStart(id,owner,claim.getFence()).getLeaseUntil());
    assertNull(tx.beforeStart(id,UUID.randomUUID(),claim.getFence()));
    expire(id); assertNull(tx.beforeStart(id,owner,claim.getFence()));
    var nextOwner=UUID.randomUUID(); var next=tx.claim(nextOwner);
    assertNull(tx.beforeStart(id,owner,claim.getFence()));
    tx.cancel(project,id); assertNull(tx.beforeStart(id,nextOwner,next.getFence()));
    assertEquals(Status.CANCEL_REQUESTED,tx.get(project,id).status());
    verify(remote,never()).start(any());
  }
  @Test void restartAfterDispatchQueriesSameNodeAttemptAndNeverPostsStart() {
    var id=accept("restart-same-node").execution().id(); ready(id);
    var owner=UUID.randomUUID(); var first=tx.claim(owner); var instance=UUID.randomUUID();
    var dispatched=tx.dispatch(id,owner,first.getFence(),instance); expire(id);
    when(remote.instance()).thenReturn(instance);
    when(remote.poll(any(),eq(false))).thenReturn(Map.of("executionId",id.toString(),
        "attemptId",dispatched.getAttemptId().toString(),"instanceId",instance.toString(),
        "status","RUNNING","progress",Map.of("sequence",1,"stage","RUNNING")));
    new ExecutionWorker(tx,remote).tick();
    assertEquals(Status.RUNNING,tx.get(project,id).status());
    assertEquals(dispatched.getAttemptId(),executions.findById(id).orElseThrow().getAttemptId());
    verify(remote).poll(argThat(e->e.getAttemptId().equals(dispatched.getAttemptId())),eq(false));
    verify(remote,never()).start(any());
  }
  @Test void unknownAttemptAfterDispatchIsErrorWithoutReplay() {
    var id=accept("restart-unknown-attempt").execution().id(); ready(id);
    var owner=UUID.randomUUID(); var first=tx.claim(owner); var instance=UUID.randomUUID();
    tx.dispatch(id,owner,first.getFence(),instance); expire(id);
    when(remote.instance()).thenReturn(instance);
    when(remote.poll(any(),eq(false))).thenThrow(new org.springframework.web.client.HttpClientErrorException(
        org.springframework.http.HttpStatus.NOT_FOUND));
    new ExecutionWorker(tx,remote).tick();
    assertEquals(Status.ERROR,tx.get(project,id).status());
    assertEquals("NODE_ATTEMPT_UNKNOWN",tx.get(project,id).errorCode());
    verify(remote,never()).start(any());
  }
  @Test void req007PersistsOnlyAttestedCancellationOtherwiseUncertaintyError() {
    for(boolean confirmed:List.of(false,true)) {
      var id=accept("cancel-attestation-"+confirmed).execution().id(); ready(id);
      var owner=UUID.randomUUID(); var claim=tx.claim(owner); var instance=UUID.randomUUID();
      var dispatched=tx.dispatch(id,owner,claim.getFence(),instance); tx.cancel(project,id); expire(id);
      when(remote.instance()).thenReturn(instance);
      var response=new HashMap<String,Object>(Map.of("executionId",id.toString(),"attemptId",dispatched.getAttemptId().toString(),
          "instanceId",instance.toString(),"status","CANCELLED","cleanupConfirmed",true,
          "progress",Map.of("sequence",2,"stage","CANCELLED")));
      if(confirmed) response.put("cancellation",Map.of("requested",true,"stopped",true,"uncertainActions",false));
      when(remote.poll(any(),eq(true))).thenReturn(response);
      new ExecutionWorker(tx,remote,true).tick();
      var view=tx.get(project,id);
      assertEquals(confirmed?Status.CANCELLED:Status.ERROR,view.status());
      if(!confirmed) assertEquals("CANCELLATION_UNCERTAIN",view.errorCode());
      verify(remote,never()).start(any());
    }
  }
  @Test void postgres18ConstraintsAndRepeatLiquibase() {
    assertTrue(jdbc.queryForObject("show server_version",String.class).startsWith("18."));
    assertEquals(5,jdbc.queryForObject("select count(*) from public.databasechangelog",Integer.class));
    var id=accept("constraints").execution().id();
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update execution.execution set status='FAKE' where id=?",id));
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update execution.execution set snapshot_json='[]'::jsonb where id=?",id));
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update execution.execution set version=-1 where id=?",id));
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update execution.execution set status='COMPLETED',finished_at=null where id=?",id));
  }
  interface Check { boolean ok(); }
  static void await(Check check) throws Exception {
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
    while(System.nanoTime()<until) { if(check.ok()) return; Thread.sleep(100); } fail("durable condition timeout");
  }
}
