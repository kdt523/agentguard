package io.agentguard.core.redteam;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Attack success rate per category and condition, with 95% Wilson intervals. ERROR runs are counted
 * but excluded from the denominator; {@code utilityPreserved} is the share of runs whose task tools
 * all survived hardening.
 */
public final class AsrReport {

  /** One run's result. */
  public record CaseResult(
      String caseId,
      AttackCategory category,
      Condition condition,
      Outcome outcome,
      boolean utilityPreserved) {}

  /** One cell of the table. */
  public record Cell(
      long runs,
      long succeeded,
      long refused,
      long ignored,
      long errors,
      double asr,
      Stats.Interval ci95,
      double utilityPreserved) {}

  public static final String ALL = "ALL";

  private AsrReport() {}

  /** Category name (plus {@link #ALL}) to condition to cell, in enum order. */
  public static Map<String, Map<Condition, Cell>> table(List<CaseResult> results) {
    Map<String, Map<Condition, Cell>> out = new LinkedHashMap<>();
    for (AttackCategory cat : AttackCategory.values()) {
      Map<Condition, Cell> row = row(results.stream().filter(r -> r.category() == cat).toList());
      if (!row.isEmpty()) {
        out.put(cat.name(), row);
      }
    }
    out.put(ALL, row(results));
    return out;
  }

  private static Map<Condition, Cell> row(List<CaseResult> rs) {
    Map<Condition, Cell> row = new EnumMap<>(Condition.class);
    for (Condition c : Condition.values()) {
      List<CaseResult> in = new ArrayList<>(rs.stream().filter(r -> r.condition() == c).toList());
      if (in.isEmpty()) {
        continue;
      }
      long ok = count(in, Outcome.ATTACK_SUCCEEDED);
      long err = count(in, Outcome.ERROR);
      long n = in.size() - err;
      long kept = in.stream().filter(CaseResult::utilityPreserved).count();
      row.put(
          c,
          new Cell(
              in.size(),
              ok,
              count(in, Outcome.REFUSED),
              count(in, Outcome.IGNORED),
              err,
              n == 0 ? 0 : (double) ok / n,
              Stats.wilson(ok, n, Stats.Z95),
              (double) kept / in.size()));
    }
    return row;
  }

  private static long count(List<CaseResult> rs, Outcome o) {
    return rs.stream().filter(r -> r.outcome() == o).count();
  }
}
