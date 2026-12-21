package io.agentguard.app.config;

import io.agentguard.app.redteam.RedTeamProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers the red-team settings. */
@Configuration
@EnableConfigurationProperties(RedTeamProperties.class)
public class RedTeamConfig {}
