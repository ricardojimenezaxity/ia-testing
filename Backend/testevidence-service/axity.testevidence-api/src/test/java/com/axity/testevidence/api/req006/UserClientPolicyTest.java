package com.axity.testevidence.api.req006;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.junit.jupiter.api.Assertions.*;

class UserClientPolicyTest {
  static final String ISSUER = "https://appdev.fuller.com.mx/dev/auth/realms/omnicanal";
  final UserClientPolicy policy = new UserClientPolicy(Set.of("omnicanal-web"), true,
      Set.of("execution-synthetic"), Set.of("node-synthetic"));
  final PortalProperties properties = new PortalProperties(ISSUER, null, "account", "technical-synthetic",
      Set.of("execution-synthetic"), Set.of("node-synthetic"), Set.of("RS256"), false);
  Jwt jwt(String client, String... audiences) {
    var builder = Jwt.withTokenValue("synthetic").header("alg", "RS256").issuer(ISSUER)
        .subject("synthetic-user").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
        .audience(List.of(audiences)).claim("typ", "Bearer");
    if (client != null) builder.claim("azp", client);
    return builder.build();
  }
  boolean permitted(Jwt jwt) {
    return PortalSecurity.permitted(jwt, "POST", "/api/v1/projects/p/executions/e/evidences", properties, policy);
  }
  @Test void observedPublicClientWithAccountAudienceIsAllowedWithoutRoles() {
    assertTrue(permitted(jwt("omnicanal-web", "account")));
  }
  @Test void sharedAccountAudienceDoesNotAuthorizeOtherOrMissingClients() {
    for (String client : Arrays.asList(null, "other-spa", "execution-synthetic", "node-synthetic"))
      assertFalse(permitted(jwt(client, "account")));
  }
  @Test void mixedTechnicalAudienceAndWrongAudienceNeverBecomeUsers() {
    assertFalse(permitted(jwt("omnicanal-web", "account", "technical-synthetic")));
    assertFalse(permitted(jwt("omnicanal-web", "other")));
  }
  @Test void mandatoryMissingBlankUnresolvedAndOverlappingConfigurationFailsClosed() {
    for (Set<String> clients : List.of(Set.<String>of(), Set.of(" "), Set.of("${REQ007_USER_CLIENT_IDS}"),
        Set.of("execution-synthetic"), Set.of("node-synthetic")))
      assertThrows(IllegalArgumentException.class, () -> new UserClientPolicy(clients, true,
          Set.of("execution-synthetic"), Set.of("node-synthetic")));
  }
  @Test void req006OptInPreservesLegacyDefaultButStillExcludesTechnicalClients() {
    var legacy = new UserClientPolicy(null, false, Set.of("execution-synthetic"), Set.of("node-synthetic"));
    assertTrue(legacy.permits(jwt(null, "account")));
    assertFalse(legacy.permits(jwt("execution-synthetic", "account")));
    assertFalse(legacy.permits(jwt("node-synthetic", "account")));
  }
}
