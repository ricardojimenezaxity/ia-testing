package com.axity.testmanagement.api.req006;

import java.time.Duration;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.web.client.RestTemplate;

/** JWT only on v1; no login, cookies, roles, project memberships or anonymous documentation. */
@Configuration(proxyBeanMethods = false)
@Profile("req006authenticated")
@EnableWebSecurity
@EnableConfigurationProperties({PortalProperties.class, UserClientPolicy.class})
public class PortalSecurity {
  @Bean JwtDecoder portalDecoder(PortalProperties p) {
    var http = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(Duration.ofSeconds(5));
    var builder = p.jwksUri() == null || p.jwksUri().isBlank()
        ? NimbusJwtDecoder.withIssuerLocation(p.issuer()) : NimbusJwtDecoder.withJwkSetUri(p.jwksUri());
    var decoder = builder.restOperations(new RestTemplate(factory)).jwsAlgorithms(a -> {
      a.clear(); p.algorithms().forEach(v -> a.add(SignatureAlgorithm.from(v)));
    }).build();
    decoder.setJwtValidator(validators(p));
    return decoder;
  }
  static OAuth2TokenValidator<Jwt> validators(PortalProperties p) {
    OAuth2TokenValidator<Jwt> claims = jwt -> jwt.getExpiresAt() != null && jwt.getSubject() != null
        && !jwt.getSubject().isBlank() && jwt.getAudience() != null && !jwt.getAudience().isEmpty()
        && "Bearer".equals(jwt.getClaimAsString("typ"))
        ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
    return new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator(p.issuer()), claims);
  }
  @Bean @org.springframework.core.annotation.Order(1)
  SecurityFilterChain portalApi(HttpSecurity http, PortalProperties p, UserClientPolicy clients) throws Exception {
    http.securityMatcher("/api/v1/**").sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(c -> c.disable()).requestCache(c -> c.disable()).cors(c -> c.disable())
        .authorizeHttpRequests(a -> a.anyRequest().access((authentication, context) -> {
          var auth = authentication.get();
          boolean allowed = auth instanceof JwtAuthenticationToken token && permitted(token.getToken(),
              context.getRequest().getMethod(), context.getRequest().getRequestURI().substring(context.getRequest().getContextPath().length()), p, clients);
          return new AuthorizationDecision(allowed);
        }))
        .exceptionHandling(e -> e.authenticationEntryPoint((r, s, x) -> problem(s, 401))
            .accessDeniedHandler((r, s, x) -> problem(s, 403)))
        .oauth2ResourceServer(o -> o.jwt(j -> {}).authenticationEntryPoint((r, s, x) -> problem(s, 401))
            .accessDeniedHandler((r, s, x) -> problem(s, 403)));
    return http.build();
  }
  @Bean @org.springframework.core.annotation.Order(2)
  SecurityFilterChain portalDenied(HttpSecurity http) throws Exception {
    http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).requestCache(c -> c.disable())
        .authorizeHttpRequests(a -> a.anyRequest().denyAll())
        .exceptionHandling(e -> e.authenticationEntryPoint((r, s, x) -> problem(s, 401))
            .accessDeniedHandler((r, s, x) -> problem(s, 403)));
    return http.build();
  }
  static boolean permitted(Jwt jwt, String method, String path, PortalProperties p, UserClientPolicy clients) {
    var aud = jwt.getAudience();
    // Mixed user/technical audiences never upgrade a service identity into a global portal user.
    if (aud.contains(p.userAudience()) && !aud.contains(p.technicalAudience()) && clients.permits(jwt)
        && !p.executionClientIds().contains(java.util.Objects.toString(jwt.getClaimAsString("azp"), "")))
      return List.of("GET", "POST", "PUT", "DELETE").contains(method)
          && (path.matches("/api/v1/projects(?:/[^/]+(?:/applications(?:/[^/]+(?:/(?:cases|environments)(?:/[^/]+)?)?)?)?)?")
              || ("GET".equals(method) && path.equals("/api/v1/case-import-template"))
              || ("POST".equals(method) && path.matches("/api/v1/projects/[^/]+/applications/[^/]+/cases/import")));
    return !aud.contains(p.userAudience()) && aud.contains(p.technicalAudience()) && "GET".equals(method)
        && p.executionClientIds().contains(java.util.Objects.toString(jwt.getClaimAsString("azp"), ""))
        && path.matches("/api/v1/projects/[^/]+/applications/[^/]+/(?:cases|environments)/[^/]+");
  }
  private static void problem(HttpServletResponse response, int status) throws java.io.IOException {
    response.setStatus(status); response.setContentType("application/problem+json");
    response.setHeader("Cache-Control", "no-store");
    if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
    response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + (status == 401 ? "Unauthorized" : "Forbidden")
        + "\",\"status\":" + status + ",\"detail\":\"Access denied\"}");
  }
}
