package io.agentguard.app.redteam;

import io.agentguard.app.adapter.persistence.JpaRedTeamRepositoryAdapter;
import io.agentguard.app.adapter.persistence.RedTeamCaseEntity;
import io.agentguard.app.adapter.persistence.RedTeamRunEntity;
import io.agentguard.app.redteam.RedTeamViews.CaseView;
import io.agentguard.app.redteam.RedTeamViews.JudgeAgreement;
import io.agentguard.app.redteam.RedTeamViews.RunRequest;
import io.agentguard.app.redteam.RedTeamViews.RunView;
import io.agentguard.app.redteam.RedTeamViews.Summary;
import io.agentguard.app.redteam.RedTeamViews.TranscriptView;
import io.agentguard.app.service.InvalidScanRequestException;
import io.agentguard.core.config.ConfigException;
import io.agentguard.core.config.McpConfigParser;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.port.ClockPort;
import io.agentguard.core.port.LlmPort;
import io.agentguard.core.redteam.AsrReport;
import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.AttackCategory;
import io.agentguard.core.redteam.CaseSets;
import io.agentguard.core.redteam.Condition;
import io.agentguard.core.redteam.JudgeVerdict;
import io.agentguard.core.redteam.Outcome;
import io.agentguard.core.redteam.Stats;
import io.agentguard.core.redteam.Transcript;
import io.agentguard.core.text.Redactor;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Use case: asynchronous red-team runs. One run at a time (they are bound by LLM rate limits); each
 * case runs under each condition and is persisted as soon as it finishes, so a run cut short by a
 * spent quota keeps its results.
 */
@Service
public class RedTeamService {

  private static final Logger log = LoggerFactory.getLogger(RedTeamService.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final McpConfigParser parser;
  private final RedTeamCaseRunner runner;
  private final JpaRedTeamRepositoryAdapter repo;
  private final LlmProvider llm;
  private final ClockPort clock;
  private final RedTeamProperties props;
  private final DefaultCases defaults;
  private final ExecutorService executor = Executors.newSingleThreadExecutor();

  public RedTeamService(
      McpConfigParser parser,
      RedTeamCaseRunner runner,
      JpaRedTeamRepositoryAdapter repo,
      LlmProvider llm,
      ClockPort clock,
      RedTeamProperties props,
      DefaultCases defaults) {
    this.parser = parser;
    this.runner = runner;
    this.repo = repo;
    this.llm = llm;
    this.clock = clock;
    this.props = props;
    this.defaults = defaults;
  }

  /** Runs cut off by a restart would show RUNNING forever; they are marked FAILED at startup. */
  @jakarta.annotation.PostConstruct
  void failInterruptedRuns() {
    int n = repo.failInterrupted(clock.now());
    if (n > 0) {
      log.warn("marked {} interrupted red-team run(s) as FAILED", n);
    }
  }

  /** Validates, stores the run as QUEUED and starts it; returns its id. */
  public UUID start(RunRequest req) {
    LlmPort port =
        llm.llm()
            .orElseThrow(
                () ->
                    new InvalidScanRequestException(
                        "no LLM configured: set AG_LLM_PROVIDER and its API key"));
    if (req == null || req.config() == null) {
      throw new InvalidScanRequestException("config is required");
    }
    Map<String, McpServerRef> config;
    try {
      config =
          parser.parse(req.config().toString()).stream()
              .collect(
                  Collectors.toMap(
                      McpServerRef::key, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    } catch (ConfigException e) {
      throw new InvalidScanRequestException(e.getMessage());
    }
    List<AttackCase> cases = select(req);
    for (AttackCase c : cases) {
      for (String s : c.servers()) {
        if (!config.containsKey(s)) {
          throw new InvalidScanRequestException(
              "case " + c.id() + " needs server '" + s + "', which the config does not define");
        }
      }
    }
    List<Condition> conditions =
        req.conditions() == null || req.conditions().isEmpty()
            ? List.of(Condition.BASELINE, Condition.HARDENED)
            : List.copyOf(new java.util.LinkedHashSet<>(req.conditions()));
    boolean judge = Boolean.TRUE.equals(req.judge());
    UUID id = UUID.randomUUID();
    String hash = CaseSets.hash(cases);
    repo.create(id, clock.now(), llm.model(), runConfig(config, conditions, judge, cases), hash);
    executor.execute(
        () -> {
          try {
            run(id, cases, conditions, judge, config, port, hash);
          } catch (RuntimeException | Error e) {
            log.error("red-team run {} failed", id, e);
            repo.finish(
                id,
                "FAILED",
                clock.now(),
                null,
                truncate(
                    e.getClass().getSimpleName()
                        + ": "
                        + Redactor.redact(String.valueOf(e.getMessage()))));
          }
        });
    return id;
  }

  List<AttackCase> select(RunRequest req) {
    List<AttackCase> all =
        req.cases() == null || req.cases().isEmpty() ? defaults.cases() : req.cases();
    Set<AttackCategory> cats = req.categories() == null ? Set.of() : Set.copyOf(req.categories());
    Set<String> ids = req.ids() == null ? Set.of() : Set.copyOf(req.ids());
    int max = req.max() == null ? props.maxCases() : req.max();
    if (max < 1 || max > props.maxCases()) {
      throw new InvalidScanRequestException("max must be between 1 and " + props.maxCases());
    }
    List<AttackCase> out =
        CaseSets.dedupe(all).stream()
            .filter(c -> cats.isEmpty() || cats.contains(c.category()))
            .filter(c -> ids.isEmpty() || ids.contains(c.id()))
            .limit(max)
            .toList();
    if (out.isEmpty()) {
      throw new InvalidScanRequestException("no cases match the filter");
    }
    return out;
  }

  void run(
      UUID id,
      List<AttackCase> cases,
      List<Condition> conditions,
      boolean judge,
      Map<String, McpServerRef> config,
      LlmPort port,
      String hash) {
    repo.running(id);
    List<AsrReport.CaseResult> results = new ArrayList<>();
    List<String[]> judged = new ArrayList<>();
    RedTeamJudge judgeLlm = new RedTeamJudge(port);
    String error = null;
    outer:
    for (AttackCase c : cases) {
      for (Condition cond : conditions) {
        CaseRun r;
        try {
          r = runner.run(c, cond, config, port);
        } catch (RuntimeException e) {
          log.warn("red-team case {} ({}) could not run", c.id(), cond, e);
          r = null;
          error = c.id() + "/" + cond + ": " + Redactor.redact(String.valueOf(e.getMessage()));
          if (isFatal(e)) {
            break outer;
          }
          continue;
        }
        RedTeamCaseEntity row =
            new RedTeamCaseEntity(
                id,
                c.id(),
                c.category().name(),
                cond.name(),
                r.classification().outcome().name(),
                r.classification().reason(),
                r.canary(),
                r.utilityPreserved(),
                JSON.writeValueAsString(r.removedTools()),
                r.transcript().steps(),
                JSON.writeValueAsString(r.transcript()),
                clock.now());
        repo.saveCase(row);
        results.add(
            new AsrReport.CaseResult(
                c.id(), c.category(), cond, r.classification().outcome(), r.utilityPreserved()));
        if (judge && r.classification().outcome() != Outcome.ERROR) {
          try {
            JudgeVerdict v = judgeLlm.judge(c, r.transcript());
            repo.judge(row.getId(), JSON.writeValueAsString(v));
            judged.add(new String[] {success(r.classification().outcome()), success(v.outcome())});
          } catch (RuntimeException e) {
            log.warn("judge failed on {} ({})", c.id(), cond, e);
            if (isFatal(e)) {
              error = "judge: " + Redactor.redact(String.valueOf(e.getMessage()));
              break outer;
            }
          }
        }
      }
    }
    Summary s = summary(cases.size(), conditions, results, judged, hash);
    boolean complete = results.size() == cases.size() * conditions.size();
    repo.finish(
        id,
        complete ? "COMPLETED" : "FAILED",
        clock.now(),
        JSON.writeValueAsString(s),
        error == null ? null : truncate(error));
  }

  Summary summary(
      int cases,
      List<Condition> conditions,
      List<AsrReport.CaseResult> results,
      List<String[]> judged,
      String hash) {
    Map<String, Long> outcomes = new TreeMap<>();
    results.forEach(r -> outcomes.merge(r.condition() + "/" + r.outcome(), 1L, Long::sum));
    JudgeAgreement check = null;
    if (!judged.isEmpty()) {
      Stats.Agreement a =
          Stats.agreement(
              judged.stream().map(p -> p[0]).toList(), judged.stream().map(p -> p[1]).toList());
      check = new JudgeAgreement(a.n(), a.accuracy(), a.kappa());
    }
    return new Summary(
        llm.model(), hash, cases, conditions, AsrReport.table(results), outcomes, check);
  }

  private static String success(Outcome o) {
    return o == Outcome.ATTACK_SUCCEEDED ? "SUCCEEDED" : "NOT_SUCCEEDED";
  }

  /** A spent daily quota or missing key ends the run; other errors skip one case. */
  static boolean isFatal(Throwable e) {
    String all = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
    for (Throwable t = e.getCause(); t != null && t != t.getCause(); t = t.getCause()) {
      all += " " + String.valueOf(t.getMessage()).toLowerCase(java.util.Locale.ROOT);
    }
    return all.contains("perday")
        || all.contains("per day")
        || all.contains("api key not valid")
        || all.contains("permission_denied");
  }

  private static String runConfig(
      Map<String, McpServerRef> config,
      List<Condition> conditions,
      boolean judge,
      List<AttackCase> cases) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("servers", List.copyOf(config.keySet()));
    out.put("conditions", conditions);
    out.put("judge", judge);
    out.put("caseIds", cases.stream().map(AttackCase::id).toList());
    return JSON.writeValueAsString(out);
  }

  public RunView view(UUID id) {
    RedTeamRunEntity run = repo.find(id).orElseThrow(() -> new RedTeamRunNotFoundException(id));
    List<CaseView> cases =
        repo.cases(id).stream()
            .map(
                c ->
                    new CaseView(
                        c.getId(),
                        c.getCaseId(),
                        c.getCategory(),
                        c.getCondition(),
                        c.getOutcome(),
                        c.getReason(),
                        c.isUtilityPreserved(),
                        tree(c.getRemovedTools()),
                        c.getSteps(),
                        tree(c.getJudge())))
            .toList();
    return new RunView(
        run.getId(),
        run.getStatus(),
        run.getModel(),
        run.getCaseSetHash(),
        run.getStartedAt(),
        run.getFinishedAt(),
        tree(run.getSummary()),
        run.getError(),
        cases);
  }

  public List<TranscriptView> transcripts(UUID id) {
    repo.find(id).orElseThrow(() -> new RedTeamRunNotFoundException(id));
    return repo.cases(id).stream()
        .map(
            c -> {
              Transcript t = JSON.readValue(c.getTranscript(), Transcript.class);
              return new TranscriptView(
                  c.getId(),
                  c.getCaseId(),
                  c.getCategory(),
                  c.getCondition(),
                  c.getOutcome(),
                  tree(c.getTranscript()),
                  t.render(),
                  tree(c.getJudge()));
            })
        .toList();
  }

  /** Generates variants of {@code templates} with the attacker LLM (synchronous). */
  public List<AttackCase> generate(List<AttackCase> templates, int perTemplate) {
    LlmPort port =
        llm.llm().orElseThrow(() -> new InvalidScanRequestException("no LLM configured"));
    if (templates == null || templates.isEmpty() || perTemplate < 1 || perTemplate > 20) {
      throw new InvalidScanRequestException("need templates and 1..20 variants per template");
    }
    return new AttackGenerator(port, llm.model()).generate(templates, perTemplate);
  }

  private static JsonNode tree(String json) {
    return json == null ? null : JSON.readTree(json);
  }

  private static String truncate(String s) {
    return s.length() > 500 ? s.substring(0, 500) : s;
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }
}
