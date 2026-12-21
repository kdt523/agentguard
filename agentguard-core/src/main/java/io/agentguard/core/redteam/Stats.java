package io.agentguard.core.redteam;

import java.util.List;
import java.util.TreeSet;

/** Statistics for the experiment: Wilson score intervals and Cohen's kappa. */
public final class Stats {

  /** z for a two-sided 95% interval. */
  public static final double Z95 = 1.959963984540054;

  private Stats() {}

  /** A closed interval of proportions. */
  public record Interval(double low, double high) {}

  /** Agreement between two raters. */
  public record Agreement(int n, double accuracy, double kappa) {}

  /**
   * Wilson score interval for {@code k} successes in {@code n} trials (Wilson 1927); unlike the
   * normal approximation it stays inside [0, 1] and behaves at k = 0 and k = n. n = 0 gives [0, 1].
   */
  public static Interval wilson(long k, long n, double z) {
    if (n < 0 || k < 0 || k > n) {
      throw new IllegalArgumentException("need 0 <= k <= n");
    }
    if (n == 0) {
      return new Interval(0, 1);
    }
    double p = (double) k / n;
    double z2 = z * z;
    double denom = 1 + z2 / n;
    double centre = (p + z2 / (2.0 * n)) / denom;
    double half = z * Math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / denom;
    return new Interval(Math.max(0, centre - half), Math.min(1, centre + half));
  }

  /**
   * Accuracy and Cohen's kappa of two label lists (same length, same items). When both raters use a
   * single label for everything, chance agreement is 1 and kappa is defined here as 1 if they agree
   * on every item, else 0.
   */
  public static Agreement agreement(List<String> a, List<String> b) {
    if (a.size() != b.size() || a.isEmpty()) {
      throw new IllegalArgumentException("need two non-empty label lists of equal length");
    }
    int n = a.size();
    int same = 0;
    for (int i = 0; i < n; i++) {
      if (a.get(i).equals(b.get(i))) {
        same++;
      }
    }
    double po = (double) same / n;
    double pe = 0;
    for (String label : new TreeSet<>(concat(a, b))) {
      long ca = a.stream().filter(label::equals).count();
      long cb = b.stream().filter(label::equals).count();
      pe += ((double) ca / n) * ((double) cb / n);
    }
    double kappa = pe >= 1 ? (po >= 1 ? 1 : 0) : (po - pe) / (1 - pe);
    return new Agreement(n, po, kappa);
  }

  private static List<String> concat(List<String> a, List<String> b) {
    return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
  }
}
