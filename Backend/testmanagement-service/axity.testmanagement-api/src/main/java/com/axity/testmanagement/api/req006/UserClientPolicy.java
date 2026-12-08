package com.axity.testmanagement.api.req006;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.security.oauth2.jwt.Jwt;

/** Optional for REQ-006 compatibility; mandatory in the REQ-007 integration overlay. */
@ConfigurationProperties("req006.security")
public record UserClientPolicy(Set<String> userClientIds, boolean requireUserClientIds,
    Set<String> executionClientIds, Set<String> nodeClientIds) {
  public UserClientPolicy {
    userClientIds = userClientIds == null ? Set.of() : Set.copyOf(userClientIds);
    executionClientIds = executionClientIds == null ? Set.of() : Set.copyOf(executionClientIds);
    nodeClientIds = nodeClientIds == null ? Set.of() : Set.copyOf(nodeClientIds);
    if ((requireUserClientIds && (userClientIds.isEmpty() || executionClientIds.isEmpty() || nodeClientIds.isEmpty()))
        || userClientIds.stream().anyMatch(v -> v.isBlank() || v.contains("${"))
        || executionClientIds.stream().anyMatch(v -> v.isBlank() || v.contains("${"))
        || nodeClientIds.stream().anyMatch(v -> v.isBlank() || v.contains("${"))
        || !java.util.Collections.disjoint(userClientIds, executionClientIds)
        || !java.util.Collections.disjoint(userClientIds, nodeClientIds))
      throw new IllegalArgumentException("REQ007_USER_CLIENT_CONFIGURATION_REQUIRED");
  }
  public boolean permits(Jwt jwt) {
    String client = java.util.Objects.toString(jwt.getClaimAsString("azp"), "");
    return !executionClientIds.contains(client) && !nodeClientIds.contains(client)
        && (userClientIds.isEmpty() || userClientIds.contains(client));
  }
}
