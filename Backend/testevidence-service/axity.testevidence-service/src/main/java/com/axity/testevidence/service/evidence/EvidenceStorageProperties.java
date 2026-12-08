package com.axity.testevidence.service.evidence;

import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("req004.storage")
@Validated
public record EvidenceStorageProperties(@NotNull Path root) { }
