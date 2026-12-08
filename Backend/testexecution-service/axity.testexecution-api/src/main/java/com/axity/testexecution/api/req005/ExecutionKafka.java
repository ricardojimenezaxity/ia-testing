package com.axity.testexecution.api.req005;

import com.axity.testexecution.service.execution.ExecutionTransactions;
import com.google.gson.*;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.*;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.backoff.FixedBackOff;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Configuration @Profile({"req005internal","req006authenticated"})
public class ExecutionKafka {
  static final String REQUESTED="qa.execution.requested.v1", INVALID="qa.execution.invalid.v1";
  private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ExecutionKafka.class);
  private final ExecutionTransactions transactions;
  private final KafkaTemplate<String,String> kafka;
  public ExecutionKafka(ExecutionTransactions transactions,KafkaTemplate<String,String> kafka) { this.transactions=transactions; this.kafka=kafka; }
  @Bean DefaultErrorHandler executionErrorHandler(KafkaListenerEndpointRegistry registry) {
    var handler=new DefaultErrorHandler((record,error)->{
      // Exhausted transient failures retain the offset and pause until explicit local recovery.
      registry.getListenerContainers().forEach(container->container.pause());
      throw new org.springframework.kafka.KafkaException("EXECUTION_CONSUMER_PAUSED",error);
    },new FixedBackOff(1000,3));
    handler.setCommitRecovered(false); handler.setAckAfterHandle(false); return handler;
  }
  @Scheduled(fixedDelayString="${req005.outbox-delay-ms:1000}",initialDelayString="${req005.outbox-initial-delay-ms:1000}") public void publish() {
    try {
      for(var event:transactions.pending()) {
        transactions.publishing(event.getId());
        var body=new JsonObject(); body.addProperty("schemaVersion",1); body.addProperty("eventId",event.getId().toString());
        body.addProperty("executionId",event.getExecutionId().toString()); body.addProperty("projectId",event.getProjectId().toString());
        kafka.send(REQUESTED,event.getExecutionId().toString(),body.toString()).get(10,TimeUnit.SECONDS);
        transactions.published(event.getId());
      }
    } catch(InterruptedException ex) { Thread.currentThread().interrupt(); }
    catch(Exception ex) { LOG.warn("event=OUTBOX_RETRY type={}",ex.getClass().getSimpleName()); }
  }
  @KafkaListener(id="req005-execution",topics=REQUESTED,groupId="${REQ005_KAFKA_GROUP:req005-execution-v1}")
  public void receive(ConsumerRecord<String,String> record,Acknowledgment acknowledgment) throws Exception {
    UUID event=null,id=null,project=null;
    try {
      if(record.value()==null || record.value().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>1024) throw new IllegalArgumentException();
      var o=JsonParser.parseString(record.value()).getAsJsonObject();
      if(!o.keySet().equals(Set.of("schemaVersion","eventId","executionId","projectId"))
          || !"1".equals(o.get("schemaVersion").toString())) throw new IllegalArgumentException();
      event=uuid(o,"eventId"); id=uuid(o,"executionId"); project=uuid(o,"projectId");
      if(!id.toString().equals(record.key())) throw new IllegalArgumentException();
    } catch(RuntimeException ex) { invalid(record); acknowledgment.acknowledge(); return; }
    // ready() returns only after its transactional interceptor committed.
    if(!transactions.ready(event,id,project)) invalid(record);
    acknowledgment.acknowledge();
  }
  private static UUID uuid(JsonObject o,String name) {
    String value=o.get(name).getAsString(); var id=UUID.fromString(value);
    if(!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException(); return id;
  }
  private void invalid(ConsumerRecord<String,String> source) throws Exception {
    // Safe diagnostic envelope, not the untrusted body (which could contain secrets).
    var body=new JsonObject(); body.addProperty("schemaVersion",1); body.addProperty("errorCode","INVALID_EXECUTION_EVENT");
    body.addProperty("sourcePartition",source.partition()); body.addProperty("sourceOffset",source.offset());
    kafka.send(INVALID,Integer.toString(source.partition()),body.toString()).get(10,TimeUnit.SECONDS);
  }
}
