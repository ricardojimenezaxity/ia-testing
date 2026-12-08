package com.axity.testevidence.api.req006;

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
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real bearer filter and decoder; no Keycloak, static signing keys or authentication shortcuts. */
class PortalSecurityTest {
  static RSAKey key;
  static HttpServer jwks;
  static AnnotationConfigWebApplicationContext context;
  static MockMvc mvc;
  static final String ISSUER="https://appdev.fuller.com.mx/dev/auth/realms/omnicanal";
  static final String COLLECTION="/api/v1/projects/"+UUID.randomUUID()+"/executions/"+UUID.randomUUID()+"/evidences";
  @BeforeAll static void setup() throws Exception {
    key=new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
    jwks=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    jwks.createContext("/jwks",x->{
      byte[] bytes=new JWKSet(key.toPublicJWK()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
      x.getResponseHeaders().set("Content-Type","application/json"); x.sendResponseHeaders(200,bytes.length);
      try(var out=x.getResponseBody()){out.write(bytes);}
    }); jwks.start();
    context=new AnnotationConfigWebApplicationContext(); context.setServletContext(new MockServletContext());
    context.getEnvironment().setActiveProfiles("req006authenticated");
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("synthetic",Map.of(
        "req006.security.issuer",ISSUER,"req006.security.jwks-uri","http://127.0.0.1:"+jwks.getAddress().getPort()+"/jwks",
        "req006.security.user-audience","users-test","req006.security.technical-audience","technical-test",
        "req006.security.execution-client-ids","execution-test","req006.security.node-client-ids","node-test",
        "req006.security.algorithms","RS256","req006.security.allow-loopback-http","true")));
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("strict-user-clients", Map.of(
        "req006.security.user-client-ids", "spa-test", "req006.security.require-user-client-ids", "true")));
    context.register(PortalSecurity.class,Endpoint.class); context.refresh();
    mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }
  @AfterAll static void close(){if(context!=null)context.close(); if(jwks!=null)jwks.stop(0);}
  @Configuration @EnableWebMvc @RestController
  static class Endpoint {
    @RequestMapping("/api/v1/**") Map<String,String> response(){return Map.of("state","ok");}
  }
  static String token(RSAKey signing,String issuer,List<String> audiences,String subject,String azp,Instant expiry,Instant nbf,String type) throws Exception {
    var claims=new JWTClaimsSet.Builder().issuer(issuer).subject(subject).audience(audiences)
        .expirationTime(Date.from(expiry)).notBeforeTime(Date.from(nbf)).claim("azp",azp).claim("typ",type).build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),claims);
    jwt.sign(new RSASSASigner(signing)); return jwt.serialize();
  }
  static String token(String aud,String subject,String azp) throws Exception {
    return token(key,ISSUER,List.of(aud),subject,azp,Instant.now().plusSeconds(120),Instant.now().minusSeconds(5),"Bearer");
  }
  @Test void signedSharedAudienceWithUnauthorizedClientIsForbidden() throws Exception {
    for (String client : Arrays.asList(null, "other-spa", "execution-test", "node-test"))
      mvc.perform(get(COLLECTION).header("Authorization", "Bearer " + token("users-test", "synthetic", client)))
          .andExpect(status().isForbidden());
  }
  @Test void missingInvalidOrQueryTokenCannotDownloadPng() throws Exception {
    mvc.perform(get(COLLECTION+"/"+UUID.randomUUID()+"/content")).andExpect(status().isUnauthorized())
        .andExpect(content().contentType("application/problem+json")).andExpect(jsonPath("$.detail").value("Access denied"));
    mvc.perform(get(COLLECTION).header("Authorization","Bearer malformed")).andExpect(status().isUnauthorized());
    mvc.perform(get(COLLECTION).param("access_token",token("users-test","a","spa-test"))).andExpect(status().isUnauthorized());
  }
  @Test void allUsersCanUploadAndDownloadAcrossProjectsWithoutRoles() throws Exception {
    for(String user:List.of("alice-test","bob-test")) {
      String bearer=token("users-test",user,"spa-test");
      for(String base:List.of(COLLECTION,COLLECTION.replaceFirst("projects/[^/]+","projects/"+UUID.randomUUID()))) {
        mvc.perform(post(base).header("Authorization","Bearer "+bearer)).andExpect(status().isOk());
        mvc.perform(get(base+"/"+UUID.randomUUID()+"/content").header("Authorization","Bearer "+bearer)).andExpect(status().isOk())
            .andExpect(cookie().doesNotExist("JSESSIONID"));
      }
    }
  }
  @Test void signatureIssuerExpiryNotBeforeAndIdTokensAreRejected() throws Exception {
    var wrong=new RSAKeyGenerator(2048).generate(); var now=Instant.now();
    for(String bearer:List.of(
        token(wrong,ISSUER,List.of("users-test"),"a","spa-test",now.plusSeconds(120),now.minusSeconds(5),"Bearer"),
        token(key,ISSUER+"/wrong",List.of("users-test"),"a","spa-test",now.plusSeconds(120),now.minusSeconds(5),"Bearer"),
        token(key,ISSUER,List.of("users-test"),"a","spa-test",now.minusSeconds(1),now.minusSeconds(5),"Bearer"),
        token(key,ISSUER,List.of("users-test"),"a","spa-test",now.plusSeconds(180),now.plusSeconds(60),"Bearer"),
        token(key,ISSUER,List.of("users-test"),"a","spa-test",now.plusSeconds(120),now.minusSeconds(5),"ID")))
      mvc.perform(get(COLLECTION).header("Authorization","Bearer "+bearer)).andExpect(status().isUnauthorized());
  }
  @Test void executionCanOnlyGetReferenceAndNodeCanOnlyPostCollection() throws Exception {
    String item=COLLECTION+"/"+UUID.randomUUID();
    String execution=token("technical-test","service-account-execution-test","execution-test");
    String node=token("technical-test","service-account-node-test","node-test");
    mvc.perform(get(item).header("Authorization","Bearer "+execution)).andExpect(status().isOk());
    for(String denied:List.of(COLLECTION,item+"/content"))
      mvc.perform(get(denied).header("Authorization","Bearer "+execution)).andExpect(status().isForbidden());
    mvc.perform(post(COLLECTION).header("Authorization","Bearer "+execution)).andExpect(status().isForbidden());
    mvc.perform(post(COLLECTION).header("Authorization","Bearer "+node)).andExpect(status().isOk());
    mvc.perform(get(item).header("Authorization","Bearer "+node)).andExpect(status().isForbidden());
    mvc.perform(post(item).header("Authorization","Bearer "+node)).andExpect(status().isForbidden());
    mvc.perform(delete(item).header("Authorization","Bearer "+node)).andExpect(status().isForbidden());
    mvc.perform(post(COLLECTION).header("Authorization","Bearer "+token("technical-test","s","other-test"))).andExpect(status().isForbidden());
  }
  @Test void wrongOrMixedAudienceNeverGivesAccess() throws Exception {
    mvc.perform(post(COLLECTION).header("Authorization","Bearer "+token("technical-test","s",null))).andExpect(status().isForbidden());
    mvc.perform(get(COLLECTION).header("Authorization","Bearer "+token("users-test","a",null))).andExpect(status().isForbidden());
    mvc.perform(get(COLLECTION).header("Authorization","Bearer "+token("other-test","a","spa-test"))).andExpect(status().isForbidden());
    String mixed=token(key,ISSUER,List.of("users-test","technical-test"),"s","node-test",Instant.now().plusSeconds(120),Instant.now().minusSeconds(5),"Bearer");
    mvc.perform(post(COLLECTION).header("Authorization","Bearer "+mixed)).andExpect(status().isForbidden());
  }
  @Test void legacyInternalDocsUnknownAndCrossOriginDenied() throws Exception {
    for(String p:List.of("/api/users","/internal/v1/health","/swagger-ui/index.html","/v3/api-docs","/api/v1/unknown"))
      mvc.perform(get(p).header("Authorization","Bearer "+token("users-test","a","spa-test"))).andExpect(r->assertTrue(r.getResponse().getStatus()>=400));
    mvc.perform(options(COLLECTION).header("Origin","https://untrusted.example.test").header("Access-Control-Request-Method","GET"))
        .andExpect(r->assertTrue(r.getResponse().getStatus()>=400)).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }
  @Test void configurationFailsClosed() {
    assertThrows(IllegalArgumentException.class,()->new PortalProperties(ISSUER,null,"same","same",Set.of("e"),Set.of("n"),Set.of("RS256"),false));
    assertThrows(IllegalArgumentException.class,()->PortalProperties.trustedUrl("http://keycloak:8080/realm",true));
  }
}
