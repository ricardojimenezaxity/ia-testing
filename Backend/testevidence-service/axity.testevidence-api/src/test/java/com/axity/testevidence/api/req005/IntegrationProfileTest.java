package com.axity.testevidence.api.req005;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import java.net.URI;
import java.net.http.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real PostgreSQL/migrations and internal profile wiring, without relaxing the production main guard. */
@EnabledIfEnvironmentVariable(named="REQ004_DISPOSABLE_DB",matches="true")
class IntegrationProfileTest {
  @org.junit.jupiter.api.io.TempDir java.nio.file.Path root;
  @Test void internalProfileWiresFacadeStorageAndController() throws Exception {
    try(var context=new SpringApplication(Req005EvidenceApplication.class).run(
        "--spring.config.location=classpath:/application-req005integration.properties",
        "--spring.profiles.active=req005integration","--server.address=127.0.0.1","--server.port=0",
        "--spring.datasource.url="+System.getenv("REQ004_DB_URL"),
        "--spring.datasource.username="+System.getenv("REQ004_DB_USER"),
        "--spring.datasource.password="+System.getenv("REQ004_DB_PASSWORD"),
        "--req004.storage.root="+root,"--spring.servlet.multipart.location="+root.resolve("multipart"))) {
      int port=((WebServerApplicationContext)context).getWebServer().getPort();
      var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+
          "/api/v1/projects/"+java.util.UUID.randomUUID()+"/executions/test/evidences")).GET().build(),HttpResponse.BodyHandlers.ofString());
      assertEquals(200,response.statusCode()); assertTrue(response.body().contains("totalElements"));
    }
  }
}
