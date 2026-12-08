package com.axity.testexecution.api.req006;

import java.nio.file.Path;
import java.util.Set;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import com.axity.testexecution.service.execution.TechnicalTokens;
import org.springframework.boot.context.properties.*;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.validation.annotation.Validated;

@Configuration(proxyBeanMethods=false) @Profile("req006authenticated")
@EnableConfigurationProperties(OutboundSecurity.Properties.class)
public class OutboundSecurity {
  @Validated @ConfigurationProperties("req006.outbound")
  public record Properties(@NotBlank String tokenEndpoint, @NotBlank String clientId, @NotNull Path clientSecretFile,
      @NotBlank String managementAudience, @NotBlank String evidenceAudience) {
    @Override public String toString() { return "OutboundProperties[redacted]"; }
  }
  @Bean TechnicalTokens technicalTokens(Properties p, PortalProperties security, UserClientPolicy clients, JwtDecoder decoder) {
    if(clients.userClientIds().contains(p.clientId()))
      throw new IllegalArgumentException("REQ007_DISTINCT_TECHNICAL_CLIENT_REQUIRED");
    if(security.userAudience().equals(p.managementAudience()) || security.userAudience().equals(p.evidenceAudience()))
      throw new IllegalArgumentException("REQ006_DISTINCT_TECHNICAL_AUDIENCE_REQUIRED");
    PortalProperties.trustedUrl(p.tokenEndpoint(),security.allowLoopbackHttp());
    return new TechnicalTokens(p.tokenEndpoint(),p.clientId(),p.clientSecretFile(),Set.copyOf(java.util.List.of(p.managementAudience(),p.evidenceAudience())),
        security.allowLoopbackHttp(),(value,audience)-> {
          var jwt=decoder.decode(value);
          if(!jwt.getAudience().contains(audience) || jwt.getAudience().contains(security.userAudience())
              || !p.clientId().equals(jwt.getClaimAsString("azp")))
            throw new IllegalStateException("REQ006_TECHNICAL_TOKEN_INVALID");
          return jwt.getExpiresAt();
        });
  }
}
