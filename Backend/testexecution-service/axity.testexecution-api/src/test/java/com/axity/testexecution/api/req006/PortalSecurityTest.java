package com.axity.testexecution.api.req006;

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

class PortalSecurityTest {
  static RSAKey key;
  static HttpServer jwks;
  static AnnotationConfigWebApplicationContext context;
  static MockMvc mvc;
  static final String ISSUER="https://appdev.fuller.com.mx/dev/auth/realms/omnicanal";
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
        "req006.security.algorithms","RS256","req006.security.allow-loopback-http","true")));
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("strict-user-clients", Map.of(
        "req006.security.user-client-ids", "spa-test", "req006.security.require-user-client-ids", "true",
        "req006.security.execution-client-ids", "execution-test", "req006.security.node-client-ids", "node-test")));
    context.register(PortalSecurity.class,Endpoint.class); context.refresh();
    mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }
  @AfterAll static void close(){if(context!=null)context.close(); if(jwks!=null)jwks.stop(0);}
  @Configuration @EnableWebMvc @RestController
  static class Endpoint {
    @RequestMapping("/api/v1/**") Map<String,String> response(){return Map.of("state","ok");}
  }
  static String token(RSAKey signing,String issuer,List<String> audiences,String subject,Instant expiry,Instant nbf,String type) throws Exception {
    var claims=new JWTClaimsSet.Builder().issuer(issuer).subject(subject).audience(audiences)
        .expirationTime(Date.from(expiry)).notBeforeTime(Date.from(nbf)).claim("azp", "spa-test").claim("typ",type).build();
    var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),claims);
    jwt.sign(new RSASSASigner(signing)); return jwt.serialize();
  }
  static String token(String aud,String subject) throws Exception {
    return token(key,ISSUER,List.of(aud),subject,Instant.now().plusSeconds(120),Instant.now().minusSeconds(5),"Bearer");
  }
  static String path(){return "/api/v1/projects/"+UUID.randomUUID()+"/executions";}
  @Test void signedSharedAudienceWithUnauthorizedClientIsForbidden() throws Exception {
    for (String client : Arrays.asList(null, "other-spa", "execution-test", "node-test")) {
      var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject("synthetic").audience("users-test")
          .expirationTime(Date.from(Instant.now().plusSeconds(60))).claim("typ", "Bearer").claim("azp", client).build();
      var signed = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
      signed.sign(new RSASSASigner(key));
      mvc.perform(post(path()).header("Authorization", "Bearer " + signed.serialize())).andExpect(status().isForbidden());
    }
  }
  @Test void missingAndMalformedBearerAreSafe401() throws Exception {
    mvc.perform(get(path())).andExpect(status().isUnauthorized()).andExpect(content().contentType("application/problem+json"))
        .andExpect(jsonPath("$.detail").value("Access denied")).andExpect(header().string("WWW-Authenticate","Bearer"));
    mvc.perform(get(path()).header("Authorization","Bearer malformed")).andExpect(status().isUnauthorized());
  }
  @Test void allUsersCanReadRequestAndCancelAcrossProjectsWithoutRoles() throws Exception {
    for(String user:List.of("alice-test","bob-test")) {
      String bearer=token("users-test",user);
      mvc.perform(get(path()).header("Authorization","Bearer "+bearer)).andExpect(status().isOk()).andExpect(cookie().doesNotExist("JSESSIONID"));
      mvc.perform(post(path()).header("Authorization","Bearer "+bearer)).andExpect(status().isOk());
      mvc.perform(post(path()+"/"+UUID.randomUUID()+"/cancel").header("Authorization","Bearer "+bearer)).andExpect(status().isOk());
      mvc.perform(get(path()+"/"+UUID.randomUUID()+"/history").header("Authorization","Bearer "+bearer)).andExpect(status().isOk());
    }
  }
  @Test void signatureIssuerTimeAndIdTokenAreValidated() throws Exception {
    var wrong=new RSAKeyGenerator(2048).generate(); var now=Instant.now();
    for(String bearer:List.of(
        token(wrong,ISSUER,List.of("users-test"),"a",now.plusSeconds(120),now.minusSeconds(5),"Bearer"),
        token(key,ISSUER+"/wrong",List.of("users-test"),"a",now.plusSeconds(120),now.minusSeconds(5),"Bearer"),
        token(key,ISSUER,List.of("users-test"),"a",now.minusSeconds(1),now.minusSeconds(5),"Bearer"),
        token(key,ISSUER,List.of("users-test"),"a",now.plusSeconds(180),now.plusSeconds(60),"Bearer"),
        token(key,ISSUER,List.of("users-test"),"a",now.plusSeconds(120),now.minusSeconds(5),"ID")))
      mvc.perform(get(path()).header("Authorization","Bearer "+bearer)).andExpect(status().isUnauthorized());
  }
  @Test void wrongOrTechnicalOrMixedAudienceHasNoPublicExecutionPermissions() throws Exception {
    for(String aud:List.of("other-test","technical-test"))
      mvc.perform(get(path()).header("Authorization","Bearer "+token(aud,"service-test"))).andExpect(status().isForbidden());
    String mixed=token(key,ISSUER,List.of("users-test","technical-test"),"s",Instant.now().plusSeconds(120),Instant.now().minusSeconds(5),"Bearer");
    mvc.perform(post(path()).header("Authorization","Bearer "+mixed)).andExpect(status().isForbidden());
  }
  @Test void legacyInternalSwaggerUnknownAndCrossOriginDenied() throws Exception {
    for(String p:List.of("/api/users","/internal/v1/health","/swagger-ui/index.html","/v3/api-docs","/api/v1/unknown"))
      mvc.perform(get(p).header("Authorization","Bearer "+token("users-test","a"))).andExpect(r->assertTrue(r.getResponse().getStatus()>=400));
    mvc.perform(options(path()).header("Origin","https://untrusted.example.test").header("Access-Control-Request-Method","GET"))
        .andExpect(r->assertTrue(r.getResponse().getStatus()>=400)).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }
  @Test void configurationFailsClosed() {
    assertThrows(IllegalArgumentException.class,()->new PortalProperties(ISSUER,null,"same","same",Set.of("RS256"),false));
    assertThrows(IllegalArgumentException.class,()->PortalProperties.trustedUrl("http://keycloak:8080/realm",true));
  }
}
