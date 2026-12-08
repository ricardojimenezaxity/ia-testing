package com.axity.testexecution.service.execution;

import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.BiFunction;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;

/** Client credentials only. Tokens are never obtained from SecurityContext, requests or persistence. */
public final class TechnicalTokens {
  private record Cached(String value, Instant expires) { }
  private final Map<String,Cached> cache = new HashMap<>();
  private final RestClient client;
  private final String clientId;
  private final Path secretFile;
  private final Set<String> audiences;
  private final BiFunction<String,String,Instant> validate;
  private final Clock clock;

  public TechnicalTokens(String endpoint, String clientId, Path secretFile, Set<String> audiences,
      boolean allowLoopbackHttp, BiFunction<String,String,Instant> validate) {
    this(endpoint, clientId, secretFile, audiences, allowLoopbackHttp, validate, Clock.systemUTC(), Duration.ofSeconds(5));
  }
  TechnicalTokens(String endpoint, String clientId, Path secretFile, Set<String> audiences,
      boolean allowLoopbackHttp, BiFunction<String,String,Instant> validate, Clock clock, Duration timeout) {
    URI u = URI.create(endpoint);
    if (u.getHost()==null || u.getUserInfo()!=null || u.getQuery()!=null || u.getFragment()!=null
        || !("https".equals(u.getScheme()) || (allowLoopbackHttp && "http".equals(u.getScheme())
            && Set.of("localhost","127.0.0.1","[::1]").contains(u.getHost())))
        || clientId==null || clientId.isBlank() || secretFile==null || !Files.isRegularFile(secretFile)
        || audiences==null || audiences.isEmpty() || audiences.stream().anyMatch(String::isBlank))
      throw new IllegalArgumentException("REQ006_TECHNICAL_CONFIGURATION_REQUIRED");
    this.clientId=clientId; this.secretFile=secretFile; this.audiences=Set.copyOf(audiences); this.validate=validate; this.clock=clock;
    var http=java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
    var factory=new JdkClientHttpRequestFactory(http); factory.setReadTimeout(timeout);
    client=RestClient.builder().baseUrl(endpoint).requestFactory(factory).build();
  }
  public synchronized String token(String audience) {
    if(!audiences.contains(audience)) throw unavailable();
    var old=cache.get(audience);
    if(old!=null && clock.instant().plusSeconds(15).isBefore(old.expires())) return old.value();
    cache.remove(audience);
    try {
      String secret=Files.readString(secretFile).strip();
      if(secret.isBlank() || secret.length()>16384) throw unavailable();
      var form=new LinkedMultiValueMap<String,String>();
      form.add("grant_type","client_credentials"); form.add("client_id",clientId);
      form.add("client_secret",secret); form.add("audience",audience);
      var response=client.post().contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
      if(response==null || !"Bearer".equalsIgnoreCase(Objects.toString(response.get("token_type"),""))
          || !(response.get("access_token") instanceof String token) || token.isBlank() || token.length()>32768
          || !(response.get("expires_in") instanceof Number seconds) || seconds.longValue()<=15 || seconds.longValue()>86400)
        throw unavailable();
      Instant jwtExpiry=validate.apply(token,audience);
      Instant expiry=clock.instant().plusSeconds(seconds.longValue());
      if(jwtExpiry.isBefore(expiry)) expiry=jwtExpiry;
      if(!clock.instant().plusSeconds(15).isBefore(expiry)) throw unavailable();
      cache.put(audience,new Cached(token,expiry)); return token;
    } catch(Exception ex) { throw unavailable(); } // Deliberately omit remote bodies, tokens and secret paths.
  }
  private static IllegalStateException unavailable() { return new IllegalStateException("REQ006_TECHNICAL_TOKEN_UNAVAILABLE"); }
}
