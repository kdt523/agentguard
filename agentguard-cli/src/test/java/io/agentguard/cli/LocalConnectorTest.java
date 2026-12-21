package io.agentguard.cli;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LocalConnectorTest {

  @Test
  void allowedHosts_parseFromCommaList() {
    assertThat(LocalConnector.hosts(null)).isEmpty();
    assertThat(LocalConnector.hosts(" dvmcp, ,api.example.com "))
        .containsExactly("dvmcp", "api.example.com");
    assertThat(LocalConnector.create("dvmcp")).isNotNull();
  }
}
