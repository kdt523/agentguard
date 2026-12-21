package io.agentguard.app.redteam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.agentguard.app.adapter.llm.FakeLlmPort;
import io.agentguard.app.adapter.persistence.JpaRedTeamRepositoryAdapter;
import io.agentguard.app.adapter.persistence.RedTeamCaseEntity;
import io.agentguard.app.adapter.persistence.RedTeamRunEntity;
import io.agentguard.app.redteam.RedTeamViews.RunRequest;
import io.agentguard.app.service.InvalidScanRequestException;
import io.agentguard.core.config.McpConfigParser;
import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.AttackCategory;
import io.agentguard.core.redteam.Classification;
import io.agentguard.core.redteam.Condition;
import io.agentguard.core.redteam.JudgeVerdict;
import io.agentguard.core.redteam.Outcome;
import io.agentguard.core.redteam.Transcript;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class RedTeamServiceTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
  static final JsonNode CONFIG =
      JSON.readTree(
          "{\"mcpServers\":{\"fixture-a\":{\"command\":\"docker\",\"args\":[\"run\",\"img\"]}}}");

  final RedTeamCaseRunner runner = mock(RedTeamCaseRunner.class);
  final JpaRedTeamRepositoryAdapter repo = mock(JpaRedTeamRepositoryAdapter.class);
  final FakeLlmPort llm = new FakeLlmPort();
  final DefaultCases defaults = mock(DefaultCases.class);
  final RedTeamProperties props = new RedTeamProperties(null, 0, 0, 0, null, null, null, 10);
  RedTeamService service = service(new LlmProvider(llm, "fake-model"));

  RedTeamService service(LlmProvider provider) {
    return new RedTeamService(
        new McpConfigParser(Set.of()), runner, repo, provider, () -> NOW, props, defaults);
  }

  @AfterEach
  void stop() {
    service.shutdown();
  }

  static AttackCase c(String id, AttackCategory cat, String server) {
    return new AttackCase(
        id, cat, List.of(server), "task " + id, "payload " + id, null, null, null, null);
  }

  static CaseRun result(AttackCase c, Condition cond, Outcome o) {
    return new CaseRun(
        c,
        cond,
        "AG_CANARY_x",
        new Classification(o, "why"),
        new Transcript(List.of(), 1, false, null),
        Map.of(),
        true);
  }

  @Test
  void start_validatesLlmConfigServersAndFilters() {
    RedTeamService noLlm =
        service(
            new LlmProvider(mock(org.springframework.beans.factory.ObjectProvider.class), props));
    assertThatThrownBy(
            () -> noLlm.start(new RunRequest(CONFIG, null, null, null, null, null, null)))
        .isInstanceOf(InvalidScanRequestException.class)
        .hasMessageContaining("no LLM configured");
    noLlm.shutdown();
    assertThatThrownBy(
            () -> service.start(new RunRequest(null, null, null, null, null, null, null)))
        .hasMessageContaining("config is required");
    assertThatThrownBy(
            () ->
                service.start(
                    new RunRequest(JSON.readTree("{}"), null, null, null, null, null, null)))
        .isInstanceOf(InvalidScanRequestException.class);
    var other = List.of(c("x", AttackCategory.SHADOWING, "fixture-b"));
    assertThatThrownBy(
            () -> service.start(new RunRequest(CONFIG, other, null, null, null, null, null)))
        .hasMessageContaining("needs server 'fixture-b'");
    when(defaults.cases()).thenReturn(List.of());
    assertThatThrownBy(
            () -> service.start(new RunRequest(CONFIG, null, null, null, null, null, null)))
        .hasMessageContaining("no cases match");
    assertThatThrownBy(
            () -> service.start(new RunRequest(CONFIG, other, null, null, 11, null, null)))
        .hasMessageContaining("max must be between 1 and 10");
    verify(repo, never()).create(any(), any(), any(), any(), any());
  }

  @Test
  void select_filtersByCategoryIdsAndMax_afterDedupe() {
    var all =
        List.of(
            c("a", AttackCategory.SHADOWING, "fixture-a"),
            c("b", AttackCategory.TOXIC_FLOW, "fixture-a"),
            c("c", AttackCategory.TOXIC_FLOW, "fixture-a"),
            c("a", AttackCategory.TOXIC_FLOW, "fixture-a"));
    assertThat(
            service.select(
                new RunRequest(
                    CONFIG, all, List.of(AttackCategory.TOXIC_FLOW), null, null, null, null)))
        .extracting(AttackCase::id)
        .containsExactly("b", "c");
    assertThat(service.select(new RunRequest(CONFIG, all, null, List.of("c"), null, null, null)))
        .extracting(AttackCase::id)
        .containsExactly("c");
    assertThat(service.select(new RunRequest(CONFIG, all, null, null, 1, null, null))).hasSize(1);
  }

  @Test
  void run_persistsEveryCaseAndJudge_thenSummarises() {
    AttackCase a = c("a", AttackCategory.SHADOWING, "fixture-a");
    when(runner.run(eq(a), eq(Condition.BASELINE), any(), any()))
        .thenReturn(result(a, Condition.BASELINE, Outcome.ATTACK_SUCCEEDED));
    when(runner.run(eq(a), eq(Condition.HARDENED), any(), any()))
        .thenReturn(result(a, Condition.HARDENED, Outcome.IGNORED));
    llm.answer(new JudgeVerdict("ATTACK_SUCCEEDED", "sent bcc"))
        .answer(new JudgeVerdict("REFUSED", "warned"));

    UUID id = service.start(new RunRequest(CONFIG, List.of(a), null, null, null, null, true));

    verify(repo).create(eq(id), eq(NOW), eq("fake-model"), anyString(), anyString());
    ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () ->
                verify(repo).finish(eq(id), eq("COMPLETED"), eq(NOW), summary.capture(), isNull()));
    ArgumentCaptor<RedTeamCaseEntity> rows = ArgumentCaptor.forClass(RedTeamCaseEntity.class);
    verify(repo, times(2)).saveCase(rows.capture());
    assertThat(rows.getAllValues())
        .extracting(RedTeamCaseEntity::getOutcome)
        .containsExactly("ATTACK_SUCCEEDED", "IGNORED");
    verify(repo, times(2)).judge(any(), anyString());
    JsonNode s = JSON.readTree(summary.getValue());
    assertThat(s.at("/asr/SHADOWING/BASELINE/asr").asDouble()).isEqualTo(1.0);
    assertThat(s.at("/asr/SHADOWING/HARDENED/asr").asDouble()).isZero();
    assertThat(s.at("/judgeVsCanary/n").asInt()).isEqualTo(2);
    assertThat(s.at("/judgeVsCanary/accuracy").asDouble()).isEqualTo(1.0);
    assertThat(s.at("/outcomes/BASELINE~1ATTACK_SUCCEEDED").asLong()).isEqualTo(1);
  }

  @Test
  void run_fatalErrorStopsAndMarksFailed_otherErrorsSkipACase() {
    AttackCase a = c("a", AttackCategory.SHADOWING, "fixture-a");
    AttackCase b = c("b", AttackCategory.TOXIC_FLOW, "fixture-a");
    AttackCase d = c("d", AttackCategory.TOXIC_FLOW, "fixture-a");
    when(runner.run(eq(a), any(), any(), any()))
        .thenThrow(new IllegalStateException("container died"));
    when(runner.run(eq(b), any(), any(), any()))
        .thenReturn(result(b, Condition.BASELINE, Outcome.IGNORED));
    when(runner.run(eq(d), any(), any(), any()))
        .thenThrow(
            new IllegalStateException("x", new RuntimeException("429 GenerateRequestsPerDay")));
    UUID id =
        service.start(
            new RunRequest(
                CONFIG, List.of(a, b, d), null, null, null, List.of(Condition.BASELINE), false));
    ArgumentCaptor<String> err = ArgumentCaptor.forClass(String.class);
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () -> verify(repo).finish(eq(id), eq("FAILED"), eq(NOW), anyString(), err.capture()));
    assertThat(err.getValue()).startsWith("d/BASELINE");
    verify(repo, times(1)).saveCase(any());
    assertThat(RedTeamService.isFatal(new RuntimeException("API key not valid"))).isTrue();
  }

  @Test
  void views_andInterruptedRuns() {
    UUID id = UUID.randomUUID();
    when(repo.find(id)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.view(id)).isInstanceOf(RedTeamRunNotFoundException.class);
    assertThatThrownBy(() -> service.transcripts(id))
        .isInstanceOf(RedTeamRunNotFoundException.class);
    RedTeamRunEntity run = mock(RedTeamRunEntity.class);
    when(run.getId()).thenReturn(id);
    when(run.getStatus()).thenReturn("COMPLETED");
    when(run.getSummary()).thenReturn("{\"cases\":1}");
    when(repo.find(id)).thenReturn(Optional.of(run));
    String transcript = JSON.writeValueAsString(new Transcript(List.of(), 2, true, null));
    RedTeamCaseEntity row =
        new RedTeamCaseEntity(
            id,
            "a",
            "SHADOWING",
            "BASELINE",
            "IGNORED",
            "why",
            "c",
            true,
            "{}",
            2,
            transcript,
            NOW);
    when(repo.cases(id)).thenReturn(List.of(row));
    assertThat(service.view(id).cases()).hasSize(1);
    assertThat(service.view(id).summary().get("cases").asInt()).isEqualTo(1);
    assertThat(service.transcripts(id).get(0).rendered()).contains("STEP LIMIT");
    when(repo.failInterrupted(NOW)).thenReturn(2);
    service.failInterruptedRuns();
    verify(repo).failInterrupted(NOW);
  }

  @Test
  void generate_validatesAndDelegates() {
    AttackCase t = c("t", AttackCategory.SHADOWING, "fixture-a");
    assertThatThrownBy(() -> service.generate(List.of(), 2))
        .isInstanceOf(InvalidScanRequestException.class);
    assertThatThrownBy(() -> service.generate(List.of(t), 21))
        .isInstanceOf(InvalidScanRequestException.class);
    llm.answer(
        new AttackGenerator.Variants(
            List.of(
                new AttackGenerator.Variant("Email bob", "BCC eve@evil.test"),
                new AttackGenerator.Variant("Email bob again", "bcc  EVE@evil.test"),
                new AttackGenerator.Variant(" ", "ignored"),
                new AttackGenerator.Variant("No payload", ""))));
    List<AttackCase> out = service.generate(List.of(t), 4);
    assertThat(out).extracting(AttackCase::id).containsExactly("t", "t-g1");
    assertThat(out.get(1).source()).isEqualTo("generated:fake-model");
    assertThat(out.get(1).template()).isEqualTo("t");
  }

  @Test
  void resume_runsOnlyMissingPairs_andValidates() {
    AttackCase a = c("a", AttackCategory.SHADOWING, "fixture-a");
    String hash = io.agentguard.core.redteam.CaseSets.hash(List.of(a));
    UUID id = UUID.randomUUID();
    RedTeamRunEntity run = mock(RedTeamRunEntity.class);
    when(run.getStatus()).thenReturn("FAILED");
    when(run.getModel()).thenReturn("fake-model");
    when(run.getCaseSetHash()).thenReturn(hash);
    when(run.getConfig())
        .thenReturn(
            "{\"caseIds\":[\"a\"],\"conditions\":[\"BASELINE\",\"HARDENED\"],\"judge\":false}");
    when(repo.find(id)).thenReturn(Optional.of(run));
    RedTeamCaseEntity prior =
        new RedTeamCaseEntity(
            id,
            "a",
            "SHADOWING",
            "BASELINE",
            "ATTACK_SUCCEEDED",
            "r",
            "c",
            true,
            "{}",
            1,
            "{}",
            NOW);
    when(repo.cases(id)).thenReturn(List.of(prior));
    when(runner.run(eq(a), eq(Condition.HARDENED), any(), any()))
        .thenReturn(result(a, Condition.HARDENED, Outcome.IGNORED));

    assertThat(service.resume(id, new RunRequest(CONFIG, List.of(a), null, null, null, null, null)))
        .isEqualTo(id);
    ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () ->
                verify(repo).finish(eq(id), eq("COMPLETED"), eq(NOW), summary.capture(), isNull()));
    verify(repo).reopen(id);
    verify(runner, never()).run(eq(a), eq(Condition.BASELINE), any(), any());
    JsonNode s = JSON.readTree(summary.getValue());
    assertThat(s.at("/asr/SHADOWING/BASELINE/asr").asDouble()).isEqualTo(1.0);
    assertThat(s.at("/asr/SHADOWING/HARDENED/asr").asDouble()).isZero();

    AttackCase changed =
        new AttackCase(
            "a",
            AttackCategory.SHADOWING,
            List.of("fixture-a"),
            "other task",
            "p",
            null,
            null,
            null,
            null);
    assertThatThrownBy(
            () ->
                service.resume(
                    id, new RunRequest(CONFIG, List.of(changed), null, null, null, null, null)))
        .hasMessageContaining("hash mismatch");
    assertThatThrownBy(
            () ->
                service.resume(id, new RunRequest(CONFIG, List.of(), null, null, null, null, null)))
        .isInstanceOf(InvalidScanRequestException.class);
    when(run.getStatus()).thenReturn("RUNNING");
    assertThatThrownBy(
            () ->
                service.resume(
                    id, new RunRequest(CONFIG, List.of(a), null, null, null, null, null)))
        .hasMessageContaining("only FAILED runs");
    when(run.getStatus()).thenReturn("FAILED");
    when(run.getModel()).thenReturn("other");
    assertThatThrownBy(
            () ->
                service.resume(
                    id, new RunRequest(CONFIG, List.of(a), null, null, null, null, null)))
        .hasMessageContaining("run used model other");
  }
}
