package com.axity.testevidence.api.req006;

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
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import com.google.gson.JsonParser;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="REQ004_DISPOSABLE_DB",matches="true")
class AuthenticatedEvidencePostgresTest {
  @TempDir java.nio.file.Path root;
  @Test void protectedMainUploadDownloadGlobalUsersTechnicalPermissionsAndAncestry() throws Exception {
    RSAKey key=new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
    HttpServer jwks=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    jwks.createContext("/jwks",x->{byte[] bytes=new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
      x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(200,bytes.length);try(var out=x.getResponseBody()){out.write(bytes);}});
    jwks.start();
    try {
      var app=new SpringApplication(Req006Application.class);
      try(var context=app.run("--spring.profiles.active=req006authenticated,req007integration","--req006.enabled=true","--server.address=127.0.0.1","--server.port=0",
          "--req006.security.user-client-ids=spa-test",
          "--spring.datasource.url="+System.getenv("REQ004_DB_URL"),"--spring.datasource.username="+System.getenv("REQ004_DB_USER"),
          "--spring.datasource.password="+System.getenv("REQ004_DB_PASSWORD"),"--req004.storage.root="+root,
          "--spring.servlet.multipart.location="+root.resolve("multipart"),"--req006.security.issuer=https://issuer.example.test/realm",
          "--req006.security.jwks-uri=http://127.0.0.1:"+jwks.getAddress().getPort()+"/jwks","--req006.security.user-audience=users-test",
          "--req006.security.technical-audience=technical-test","--req006.security.execution-client-ids=execution-test",
          "--req006.security.node-client-ids=node-test","--req006.security.algorithms=RS256","--req006.security.allow-loopback-http=true")) {
        String base="http://127.0.0.1:"+((WebServerApplicationContext)context).getWebServer().getPort();
        var client=HttpClient.newHttpClient();
        String alice=token(key,"users-test","alice-test","spa-test"),bob=token(key,"users-test","bob-test","spa-test");
        String node=token(key,"technical-test","node-account-test","node-test"),execution=token(key,"technical-test","execution-account-test","execution-test");
        String project=UUID.randomUUID().toString(),run=UUID.randomUUID().toString();
        String path="/api/v1/projects/"+project+"/executions/"+run+"/evidences";
        assertEquals(401,get(client,base+path,null).statusCode());
        var pngOut=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_ARGB),"PNG",pngOut);
        byte[] png=pngOut.toByteArray(); String boundary="req006"+UUID.randomUUID().toString().replace("-","");
        var multipart=new java.io.ByteArrayOutputStream();
        multipart.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"caseId\"\r\n\r\ncase-test\r\n--"+boundary
            +"\r\nContent-Disposition: form-data; name=\"artifactKey\"\r\n\r\n"+UUID.randomUUID()+"\r\n--"+boundary
            +"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"test.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        multipart.write(png); multipart.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var upload=client.send(HttpRequest.newBuilder(URI.create(base+path)).header("Authorization","Bearer "+node).header("Idempotency-Key",UUID.randomUUID().toString())
            .header("Content-Type","multipart/form-data; boundary="+boundary).POST(HttpRequest.BodyPublishers.ofByteArray(multipart.toByteArray())).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(201,upload.statusCode()); String id=JsonParser.parseString(new String(upload.body(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().get("id").getAsString();
        assertEquals(200,get(client,base+path+"/"+id,execution).statusCode());
        assertEquals(403,get(client,base+path+"/"+id,node).statusCode());
        assertEquals(403,get(client,base+path+"/"+id+"/content",execution).statusCode());
        assertEquals(401,get(client,base+path+"/"+id+"/content",null).statusCode());
        for(String user:List.of(alice,bob)) {
          var download=get(client,base+path+"/"+id+"/content",user);assertEquals(200,download.statusCode());assertArrayEquals(png,download.body());
          assertEquals(404,get(client,base+path.replace(project,UUID.randomUUID().toString())+"/"+id,user).statusCode());
        }
      }
    } finally {jwks.stop(0);}
  }
  static String token(RSAKey key,String audience,String subject,String azp) throws Exception {
    var claims=new JWTClaimsSet.Builder().issuer("https://issuer.example.test/realm").subject(subject).audience(audience)
        .expirationTime(Date.from(Instant.now().plusSeconds(300))).claim("typ","Bearer").claim("azp",azp).build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),claims);
    jwt.sign(new RSASSASigner(key));return jwt.serialize();
  }
  static HttpResponse<byte[]> get(HttpClient c,String url,String token) throws Exception {
    var b=HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(10));
    if(token!=null)b.header("Authorization","Bearer "+token);
    return c.send(b.GET().build(),HttpResponse.BodyHandlers.ofByteArray());
  }
}
