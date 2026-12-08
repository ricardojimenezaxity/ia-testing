package com.axity.testexecution.api.req006;

import com.axity.testexecution.service.execution.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual protected application, PostgreSQL and embedded Kafka. Remote engine/token transport mocked separately. */
@SpringBootTest(classes=Req006Application.class,properties={"req006.enabled=true","server.address=127.0.0.1",
    "req005.integration-enabled=true","req005.management-url=http://management:9090","req005.evidence-url=http://evidence:9091",
    "req005.node-url=http://aiagent:3000","req005.fixture-url=http://test-fixture:8080",
    "req005.worker-initial-delay-ms=3600000","req005.outbox-initial-delay-ms=3600000",
    "req006.security.issuer=https://issuer.example.test/realm","req006.security.user-audience=users-test",
    "req006.security.technical-audience=technical-test","req006.security.algorithms=RS256","req006.security.allow-loopback-http=true",
    "req006.outbound.token-endpoint=https://issuer.example.test/token","req006.outbound.client-id=execution-test",
    "req006.outbound.client-secret-file=unused-test-path","req006.outbound.management-audience=management-test",
    "req006.outbound.evidence-audience=evidence-test","req006.security.user-client-ids=spa-test",
    "req006.security.execution-client-ids=execution-test","req006.security.node-client-ids=node-test"})
@ActiveProfiles({"req006authenticated","req007integration"}) @AutoConfigureMockMvc
@EmbeddedKafka(partitions=1,topics={"qa.execution.requested.v1","qa.execution.invalid.v1"},bootstrapServersProperty="spring.kafka.bootstrap-servers")
@EnabledIfEnvironmentVariable(named="REQ005_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:.*")
class AuthenticatedExecutionPostgresTest {
  static HttpServer jwks;
  static RSAKey key;
  @DynamicPropertySource static void properties(DynamicPropertyRegistry r) throws Exception {
    key=new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
    jwks=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    jwks.createContext("/jwks",x->{byte[] bytes=new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
      x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(200,bytes.length);try(var out=x.getResponseBody()){out.write(bytes);}});
    jwks.start();
    r.add("req006.security.jwks-uri",()->"http://127.0.0.1:"+jwks.getAddress().getPort()+"/jwks");
    r.add("spring.datasource.url",()->System.getenv("REQ005_TEST_DB_URL"));
    r.add("spring.datasource.username",()->System.getenv("REQ005_TEST_DB_USER"));
    r.add("spring.datasource.password",()->System.getenv("REQ005_TEST_DB_PASSWORD"));
  }
  @AfterAll static void close(){if(jwks!=null)jwks.stop(0);}
  @Autowired MockMvc mvc;
  @MockitoBean RemoteClients remote;
  @MockitoBean TechnicalTokens tokens;
  @Test void authenticatedUsersShareProjectsAndAncestryStillApplies() throws Exception {
    UUID project=UUID.randomUUID(),app=UUID.randomUUID(),caseId=UUID.randomUUID(),env=UUID.randomUUID();
    when(remote.snapshot(eq(project),any())).thenReturn(Map.of("caseRevision",1,"instructions","Saluda a Ana","expectedText","Hola","baseUrl","http://test-fixture:8080"));
    String root="/api/v1/projects/"+project+"/executions";
    String body="{\"applicationId\":\""+app+"\",\"caseId\":\""+caseId+"\",\"environmentId\":\""+env+"\"}";
    mvc.perform(get(root)).andExpect(status().isUnauthorized());
    var response=mvc.perform(post(root).header("Authorization","Bearer "+token("alice-test")).header("Idempotency-Key",UUID.randomUUID().toString())
        .contentType("application/json").content(body)).andExpect(status().isAccepted()).andReturn();
    String location=response.getResponse().getHeader("Location");
    mvc.perform(get(location).header("Authorization","Bearer "+token("bob-test"))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("QUEUED"));
    mvc.perform(get(location.replace(project.toString(),UUID.randomUUID().toString())).header("Authorization","Bearer "+token("bob-test"))).andExpect(status().isNotFound());
    mvc.perform(post(location+"/cancel").header("Authorization","Bearer "+token("bob-test"))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
  }
  static String token(String subject) throws Exception {
    var claims=new JWTClaimsSet.Builder().issuer("https://issuer.example.test/realm").subject(subject).audience("users-test")
        .expirationTime(Date.from(Instant.now().plusSeconds(300))).claim("typ","Bearer").claim("azp","spa-test").build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),claims);
    jwt.sign(new RSASSASigner(key));return jwt.serialize();
  }
}
