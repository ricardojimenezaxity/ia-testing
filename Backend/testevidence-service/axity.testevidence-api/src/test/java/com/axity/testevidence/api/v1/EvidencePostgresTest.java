package com.axity.testevidence.api.v1;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.*;
import java.sql.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in only: disposable PostgreSQL 18 created by scripts/verify-req004.ps1, never H2. */
@EnabledIfEnvironmentVariable(named="REQ004_DISPOSABLE_DB", matches="true")
class EvidencePostgresTest {
  @TempDir java.nio.file.Path root;
  final HttpClient client=HttpClient.newHttpClient();
  final ObjectMapper json=new ObjectMapper();
  org.springframework.context.ConfigurableApplicationContext start() {
    return new SpringApplication(Req004Application.class).run(
        "--spring.profiles.active=req004","--server.port=0","--req004.storage.root="+root,
        "--spring.servlet.multipart.location="+root.resolve("multipart"));
  }
  Connection connection() throws SQLException {
    return DriverManager.getConnection(System.getenv("REQ004_DB_URL"),System.getenv("REQ004_DB_USER"),System.getenv("REQ004_DB_PASSWORD"));
  }
  @Test void migrationHttpPersistenceAndContextRestart() throws Exception {
    Map<String,String> checksums=new TreeMap<>();
    byte[] png;
    var out=new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB),"PNG",out); png=out.toByteArray();
    String project=UUID.randomUUID().toString(), evidenceId;
    var recoverable=new ArrayList<UUID>();
    UUID missingId, corruptId;
    String orphanKey;
    try(var context=start(); var db=connection()) {
      assertEquals(18,db.getMetaData().getDatabaseMajorVersion());
      try(var statement=db.createStatement();var rs=statement.executeQuery("SELECT id,md5sum FROM public.databasechangelog ORDER BY id")) {
        while(rs.next()) checksums.put(rs.getString(1),rs.getString(2));
      }
      assertEquals(Set.of("req004000schema","req004001metadata","req004002indexes"),checksums.keySet());
      try(var statement=db.createStatement();var rs=statement.executeQuery("SELECT count(*) FROM information_schema.tables WHERE table_schema='evidence' AND table_type='BASE TABLE'")) {
        rs.next(); assertEquals(1,rs.getInt(1));
      }
      try(var statement=db.createStatement();var rs=statement.executeQuery("SELECT count(*) FROM information_schema.table_constraints WHERE table_schema='evidence' AND constraint_type='UNIQUE'")) {
        rs.next(); assertEquals(2,rs.getInt(1));
      }
      try(var statement=db.createStatement();var rs=statement.executeQuery("SELECT count(*) FROM pg_indexes WHERE schemaname='evidence' AND indexname='ix_evidence_project_execution_created_id'")) {
        rs.next(); assertEquals(1,rs.getInt(1));
      }
      String base=base(context,project);
      byte[] mcpCapture=Req001PngCompatibilityTest.capture();
      com.axity.testevidence.service.evidence.PngValidator.validate(mcpCapture);
      var mcpResponse=upload(base,"mcp-capture","mcp-case",mcpCapture);
      assertEquals(201,mcpResponse.statusCode());
      var mcpNode=json.readTree(mcpResponse.body());
      assertEquals(Req001PngCompatibilityTest.SHA256,mcpNode.get("sha256").asText());
      assertEquals(9848,mcpNode.get("sizeBytes").asInt());
      var mcpDownload=get(base+"/"+mcpNode.get("id").asText()+"/content");
      assertEquals(200,mcpDownload.statusCode()); assertArrayEquals(mcpCapture,mcpDownload.body());
      var mcpRepeat=upload(base,"mcp-capture","mcp-case",mcpCapture);
      assertEquals(200,mcpRepeat.statusCode());
      assertEquals(mcpNode.get("id").asText(),json.readTree(mcpRepeat.body()).get("id").asText());
      var response=upload(base,"key","case",png); assertEquals(201,response.statusCode());
      var node=json.readTree(response.body()); evidenceId=node.get("id").asText();
      assertEquals("AVAILABLE",node.get("state").asText());
      assertEquals(com.axity.testevidence.service.evidence.EvidenceStorage.hash(png),node.get("sha256").asText());
      assertFalse(node.has("storageKey"));
      assertEquals(200,upload(base,"key","case",png).statusCode());
      assertEquals(409,upload(base,"key","other",png).statusCode());
      var content=get(base+"/"+evidenceId+"/content"); assertEquals(200,content.statusCode()); assertArrayEquals(png,content.body());
      assertEquals("nosniff",content.headers().firstValue("X-Content-Type-Options").orElseThrow());
      assertEquals(404,get(base.replace(project,UUID.randomUUID().toString())+"/"+evidenceId).statusCode());
      var list=json.readTree(get(base+"?caseId=case").body()); assertEquals(1,list.get("totalElements").asInt());
      assertEquals(400,get(base+"?size=101").statusCode());
      assertEquals(400,get(base+"?page=2147483647&size=100").statusCode());
      assertEquals(422,upload(base,"bad","case",new byte[]{1,2}).statusCode());
      var futures=new ArrayList<java.util.concurrent.CompletableFuture<HttpResponse<byte[]>>>();
      for(int i=0;i<4;i++) futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
        try { return upload(base,"parallel","case",png); } catch(Exception ex) { throw new RuntimeException(ex); }
      }));
      int created=0;
      for(var future:futures) { int status=future.get().statusCode(); assertTrue(Set.of(200,201,409).contains(status)); if(status==201) created++; }
      assertEquals(1,created);
      // Constraint negative test in this disposable database only; statement is atomic.
      try(var statement=db.createStatement()) {
        assertThrows(SQLException.class,() -> statement.executeUpdate("UPDATE evidence.evidence SET size_bytes=0"));
      }
      var storage=context.getBean(com.axity.testevidence.service.evidence.EvidenceStorage.class);
      var metadata=context.getBean(com.axity.testevidence.service.evidence.EvidenceMetadata.class);
      // Crash-boundary equivalents: committed PENDING before move and after move, real DB/FS.
      for(boolean publish:new boolean[]{false,true}) {
        var staged=storage.stage(new java.io.ByteArrayInputStream(png));
        var pending=pending(project,staged);
        metadata.reserve(pending);
        if(publish) storage.publish(staged);
        recoverable.add(pending.getId());
      }
      var missing=storage.stage(new java.io.ByteArrayInputStream(png));
      var pendingMissing=pending(project,missing); metadata.reserve(pendingMissing); missingId=pendingMissing.getId();
      java.nio.file.Files.delete(root.resolve("staging").resolve(missing.key()));
      var damaged=storage.stage(new java.io.ByteArrayInputStream(png));
      var availableCorrupt=pending(project,damaged); metadata.reserve(availableCorrupt); storage.publish(damaged);
      metadata.available(availableCorrupt.getId()); corruptId=availableCorrupt.getId();
      java.nio.file.Files.write(root.resolve("files").resolve(damaged.key()),new byte[]{1,2,3});
      orphanKey=storage.stage(new java.io.ByteArrayInputStream(png)).key();
    }
    try(var restarted=start();var db=connection()) {
      assertArrayEquals(png,get(base(restarted,project)+"/"+evidenceId+"/content").body());
      Map<String,String> after=new TreeMap<>();
      try(var statement=db.createStatement();var rs=statement.executeQuery("SELECT id,md5sum FROM public.databasechangelog")) {
        while(rs.next()) after.put(rs.getString(1),rs.getString(2));
      }
      assertEquals(checksums,after);
      String base=base(restarted,project);
      for(UUID recovered:recoverable) {
        assertEquals("AVAILABLE",json.readTree(get(base+"/"+recovered).body()).get("state").asText());
        var downloaded=get(base+"/"+recovered+"/content"); assertEquals(200,downloaded.statusCode()); assertArrayEquals(png,downloaded.body());
      }
      for(UUID error:List.of(missingId,corruptId)) {
        assertEquals("ERROR",json.readTree(get(base+"/"+error).body()).get("state").asText());
        assertEquals(409,get(base+"/"+error+"/content").statusCode());
      }
      assertTrue(java.nio.file.Files.exists(root.resolve("staging").resolve(orphanKey)));
      assertArrayEquals(png,java.nio.file.Files.readAllBytes(root.resolve("staging").resolve(orphanKey)));
    }
  }
  com.axity.testevidence.model.evidence.EvidenceEntity pending(String project,
      com.axity.testevidence.service.evidence.EvidenceStorage.Staged staged) {
    var entity=new com.axity.testevidence.model.evidence.EvidenceEntity();
    entity.setId(UUID.randomUUID()); entity.setProjectId(UUID.fromString(project)); entity.setExecutionId("exec");
    entity.setIdempotencyKey(UUID.randomUUID().toString()); entity.setMediaType("image/png");
    entity.setStorageKey(staged.key()); entity.setSha256(staged.sha256()); entity.setSizeBytes(staged.size());
    entity.setState("PENDING"); entity.setCreatedAt(java.time.Instant.now()); return entity;
  }
  String base(org.springframework.context.ConfigurableApplicationContext context,String project) {
    return "http://127.0.0.1:"+((WebServerApplicationContext)context).getWebServer().getPort()+"/api/v1/projects/"+project+"/executions/exec/evidences";
  }
  HttpResponse<byte[]> get(String url) throws Exception {
    return client.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
  }
  HttpResponse<byte[]> upload(String url,String key,String caseId,byte[] png) throws Exception {
    String boundary="req004boundary";
    var out=new ByteArrayOutputStream();
    out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"caseId\"\r\n\r\n"+caseId+"\r\n--"+boundary
        +"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"ignored.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    out.write(png); out.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    return client.send(HttpRequest.newBuilder(URI.create(url)).header("Idempotency-Key",key)
        .header("Content-Type","multipart/form-data; boundary="+boundary)
        .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),HttpResponse.BodyHandlers.ofByteArray());
  }
}
