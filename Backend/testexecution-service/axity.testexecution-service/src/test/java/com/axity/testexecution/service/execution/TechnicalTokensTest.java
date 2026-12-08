package com.axity.testexecution.service.execution;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TechnicalTokensTest {
  @TempDir Path directory;
  HttpServer server;
  AtomicInteger requests;
  AtomicReference<String> form;
  AtomicReference<String> authorization;
  AtomicReference<String> response;
  AtomicInteger status;
  AtomicLong delay;
  Path secret;
  String endpoint;
  static class MutableClock extends Clock {
    Instant now=Instant.now();
    public java.time.ZoneId getZone(){return ZoneOffset.UTC;}
    public Clock withZone(java.time.ZoneId zone){return this;}
    public Instant instant(){return now;}
  }
  MutableClock clock;
  @BeforeEach void setup() throws Exception {
    clock=new MutableClock(); secret=directory.resolve("ephemeral-secret");
    Files.writeString(secret,UUID.randomUUID().toString()); // Generated per test, never a credential fixture.
    requests=new AtomicInteger(); form=new AtomicReference<>(); authorization=new AtomicReference<>();
    response=new AtomicReference<>("{\"access_token\":\"synthetic-test-token\",\"token_type\":\"Bearer\",\"expires_in\":60}");
    status=new AtomicInteger(200); delay=new AtomicLong();
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/token",x->{
      requests.incrementAndGet(); form.set(new String(x.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
      authorization.set(x.getRequestHeaders().getFirst("Authorization"));
      try {Thread.sleep(delay.get());}catch(InterruptedException ex){Thread.currentThread().interrupt();}
      byte[] bytes=response.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
      x.getResponseHeaders().set("Content-Type","application/json");
      try { x.sendResponseHeaders(status.get(),bytes.length); try(var out=x.getResponseBody()){out.write(bytes);} }
      catch(java.io.IOException ignored){x.close();} // Timeout test closes the requesting socket.
    }); server.start(); endpoint="http://127.0.0.1:"+server.getAddress().getPort()+"/token";
  }
  @AfterEach void close(){if(server!=null)server.stop(0);}
  TechnicalTokens provider(){return new TechnicalTokens(endpoint,"execution-test",secret,Set.of("management-test","evidence-test"),true,
      (token,audience)->clock.instant().plusSeconds(120),clock,Duration.ofSeconds(2));}
  @Test void clientCredentialsOnlyAndCacheSeparatedByAudienceAndExpiry() {
    var p=provider();
    assertEquals("synthetic-test-token",p.token("management-test"));
    assertEquals("synthetic-test-token",p.token("management-test")); assertEquals(1,requests.get());
    assertTrue(form.get().contains("grant_type=client_credentials")); assertTrue(form.get().contains("client_id=execution-test"));
    assertTrue(form.get().contains("audience=management-test")); assertFalse(form.get().contains("refresh_token")); assertNull(authorization.get());
    p.token("evidence-test"); assertEquals(2,requests.get());
    clock.now=clock.now.plusSeconds(46); p.token("management-test"); assertEquals(3,requests.get());
    assertThrows(IllegalStateException.class,()->p.token("user-test")); assertEquals(3,requests.get());
  }
  @Test void rejectionIsSafeAndDoesNotCacheOrLeakRemoteBody() {
    var p=provider(); status.set(401); response.set("remote-body-must-not-leak");
    var ex=assertThrows(IllegalStateException.class,()->p.token("management-test"));
    assertEquals("REQ006_TECHNICAL_TOKEN_UNAVAILABLE",ex.getMessage()); assertNull(ex.getCause());
    assertThrows(IllegalStateException.class,()->p.token("management-test")); assertEquals(2,requests.get());
  }
  @Test void responseTypeExpiryAndSignatureValidationFailClosed() {
    for(String bad:List.of("{}","{\"access_token\":\"x\",\"token_type\":\"Basic\",\"expires_in\":60}",
        "{\"access_token\":\"x\",\"token_type\":\"Bearer\",\"expires_in\":1}")) {
      response.set(bad); assertThrows(IllegalStateException.class,()->provider().token("management-test"));
    }
    response.set("{\"access_token\":\"x\",\"token_type\":\"Bearer\",\"expires_in\":60}");
    var p=new TechnicalTokens(endpoint,"execution-test",secret,Set.of("management-test"),true,
        (token,audience)->{throw new IllegalArgumentException("signature rejected");},clock,Duration.ofSeconds(2));
    assertThrows(IllegalStateException.class,()->p.token("management-test"));
  }
  @Test void noExpiredFallbackAndBoundedTimeout() {
    var p=provider(); p.token("management-test"); clock.now=clock.now.plusSeconds(61); status.set(503);
    assertThrows(IllegalStateException.class,()->p.token("management-test"));
    status.set(200); delay.set(500);
    var shortTimeout=new TechnicalTokens(endpoint,"execution-test",secret,Set.of("management-test"),true,
        (token,audience)->clock.instant().plusSeconds(120),clock,Duration.ofMillis(50));
    assertTimeoutPreemptively(Duration.ofSeconds(3),()->assertThrows(IllegalStateException.class,()->shortTimeout.token("management-test")));
  }
  @Test void unsafeConfigurationAndMissingSecretAreRejected() {
    assertThrows(IllegalArgumentException.class,()->new TechnicalTokens("http://keycloak:8080/token","e",secret,Set.of("m"),true,(t,a)->Instant.now()));
    assertThrows(IllegalArgumentException.class,()->new TechnicalTokens(endpoint,"e",directory.resolve("missing"),Set.of("m"),true,(t,a)->Instant.now()));
  }
}
