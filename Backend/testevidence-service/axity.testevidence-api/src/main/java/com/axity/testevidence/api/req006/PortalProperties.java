package com.axity.testevidence.api.req006;

import java.net.URI;
import java.util.Set;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated @ConfigurationProperties("req006.security")
public record PortalProperties(@NotBlank String issuer, String jwksUri,
    @NotBlank String userAudience, @NotBlank String technicalAudience,
    @NotEmpty Set<@NotBlank String> executionClientIds, @NotEmpty Set<@NotBlank String> nodeClientIds,
    @NotEmpty Set<String> algorithms, boolean allowLoopbackHttp) {
  public PortalProperties {
    if (issuer == null || userAudience == null || technicalAudience == null
        || userAudience.isBlank() || technicalAudience.isBlank() || userAudience.equals(technicalAudience)
        || algorithms == null || algorithms.isEmpty()
        || !Set.of("RS256", "RS384", "RS512", "ES256", "ES384", "ES512").containsAll(algorithms))
      throw new IllegalArgumentException("REQ006_SECURITY_CONFIGURATION_REQUIRED");
    trustedUrl(issuer, allowLoopbackHttp);
    if (jwksUri != null && !jwksUri.isBlank()) trustedUrl(jwksUri, allowLoopbackHttp);
  }
  public static void trustedUrl(String value, boolean allowLoopbackHttp) {
    try {
      URI u = URI.create(value);
      if (u.getHost() != null && u.getUserInfo() == null && u.getQuery() == null && u.getFragment() == null
          && ("https".equals(u.getScheme()) || (allowLoopbackHttp && "http".equals(u.getScheme())
              && Set.of("localhost", "127.0.0.1", "[::1]").contains(u.getHost())))) return;
    } catch (RuntimeException ignored) { /* Fixed safe diagnostic. */ }
    throw new IllegalArgumentException("REQ006_TRUSTED_HTTPS_URL_REQUIRED");
  }
}
