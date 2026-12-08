package com.axity.testmanagement.api.req006;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import com.google.gson.JsonParser;
import static org.junit.jupiter.api.Assertions.*;

/** Starts the actual protected entry point against approved migrations and a fresh PostgreSQL. */
@EnabledIfEnvironmentVariable(named="REQ003_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:.*")
class AuthenticatedManagementPostgresTest {
  @Test void protectedMainCrudGlobalUsersAndAncestry() throws Exception {
    RSAKey key=new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
    HttpServer jwks=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    jwks.createContext("/jwks",x->{byte[] bytes=new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
      x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(200,bytes.length);try(var out=x.getResponseBody()){out.write(bytes);}});
    jwks.start();
    try {
      var app=new SpringApplication(Req006Application.class);
      try(var context=app.run("--spring.profiles.active=req006authenticated,req007integration","--req006.enabled=true","--server.address=127.0.0.1","--server.port=0",
          "--req006.security.user-client-ids=spa-test","--req006.security.node-client-ids=node-test",
          "--spring.datasource.url="+System.getenv("REQ003_TEST_DB_URL"),"--spring.datasource.username="+System.getenv("REQ003_TEST_DB_USER"),
          "--spring.datasource.password="+System.getenv("REQ003_TEST_DB_PASSWORD"),"--req006.security.issuer=https://issuer.example.test/realm",
          "--req006.security.jwks-uri=http://127.0.0.1:"+jwks.getAddress().getPort()+"/jwks","--req006.security.user-audience=users-test",
          "--req006.security.technical-audience=technical-test","--req006.security.execution-client-ids=execution-test",
          "--req006.security.algorithms=RS256","--req006.security.allow-loopback-http=true")) {
        String base="http://127.0.0.1:"+((WebServerApplicationContext)context).getWebServer().getPort();
        var client=HttpClient.newHttpClient();
        String alice=token(key,"alice-test"),bob=token(key,"bob-test");
        assertEquals(401,send(client,base,"GET","/api/v1/projects",null,null).statusCode());
        var project=send(client,base,"POST","/api/v1/projects",alice,"{\"code\":\"P"+UUID.randomUUID()+"\",\"name\":\"Auth test\"}");
        assertEquals(201,project.statusCode()); String id=JsonParser.parseString(project.body()).getAsJsonObject().get("id").getAsString();
        assertEquals(200,send(client,base,"GET","/api/v1/projects/"+id,bob,null).statusCode());
        var application=send(client,base,"POST","/api/v1/projects/"+id+"/applications",bob,"{\"code\":\"APP\",\"name\":\"Test\"}");
        assertEquals(201,application.statusCode()); String child=JsonParser.parseString(application.body()).getAsJsonObject().get("id").getAsString();
        assertEquals(404,send(client,base,"GET","/api/v1/projects/"+UUID.randomUUID()+"/applications/"+child,alice,null).statusCode());
        assertEquals(200,send(client,base,"GET","/api/v1/projects/"+id+"/applications/"+child,alice,null).statusCode());
        assertEquals(401,send(client,base,"GET","/api/users",alice,null).statusCode());
      }
    } finally {jwks.stop(0);}
  }
  static String token(RSAKey key,String subject) throws Exception {
    var claims=new JWTClaimsSet.Builder().issuer("https://issuer.example.test/realm").subject(subject).audience("users-test")
        .expirationTime(Date.from(Instant.now().plusSeconds(300))).claim("typ","Bearer").claim("azp","spa-test").build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),claims);
    jwt.sign(new RSASSASigner(key));return jwt.serialize();
  }
  static HttpResponse<String> send(HttpClient c,String base,String method,String path,String token,String body) throws Exception {
    var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(java.time.Duration.ofSeconds(10));
    if(token!=null)b.header("Authorization","Bearer "+token);
    if(body!=null)b.header("Content-Type","application/json");
    return c.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
  }
}
