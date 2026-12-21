package io.agentguard.core.drift;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Word-level diff with Myers' O((N+M)·D) greedy algorithm ("An O(ND) Difference Algorithm and Its
 * Variations", 1986). Text is split into words and whitespace runs, so joining all EQUAL and INSERT
 * edits rebuilds the new text exactly, and EQUAL and DELETE edits rebuild the old text.
 */
public final class WordDiff {

  private static final Pattern TOKEN = Pattern.compile("\\s+|[^\\s]+");

  /** What happened to a run of text. */
  public enum Op {
    EQUAL,
    DELETE,
    INSERT
  }

  /** One run of consecutive tokens with the same operation. */
  public record Edit(Op op, String text) {
    public Edit {
      Objects.requireNonNull(op, "op");
      text = text == null ? "" : text;
    }
  }

  private WordDiff() {}

  /** Splits text into alternating word and whitespace tokens. */
  public static List<String> tokens(String text) {
    List<String> out = new ArrayList<>();
    Matcher m = TOKEN.matcher(text == null ? "" : text);
    while (m.find()) {
      out.add(m.group());
    }
    return out;
  }

  /** Minimal edit script from {@code oldText} to {@code newText}, adjacent same-op runs merged. */
  public static List<Edit> diff(String oldText, String newText) {
    return merge(diff(tokens(oldText), tokens(newText)));
  }

  /** Text that was inserted, runs joined by " … ". Empty when nothing was inserted. */
  public static String inserted(List<Edit> edits) {
    return String.join(
        " … ", edits.stream().filter(e -> e.op() == Op.INSERT).map(e -> e.text().strip()).toList());
  }

  /**
   * Token-level Myers diff. Forward pass records the furthest-reaching x per diagonal k for each
   * edit distance d; backtracking those snapshots yields the script.
   */
  static List<Edit> diff(List<String> a, List<String> b) {
    int n = a.size();
    int m = b.size();
    int max = n + m;
    int offset = max + 1;
    int[] v = new int[2 * max + 3];
    List<int[]> trace = new ArrayList<>();
    outer:
    for (int d = 0; d <= max; d++) {
      trace.add(v.clone());
      for (int k = -d; k <= d; k += 2) {
        int x =
            (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1]))
                ? v[offset + k + 1]
                : v[offset + k - 1] + 1;
        int y = x - k;
        while (x < n && y < m && a.get(x).equals(b.get(y))) {
          x++;
          y++;
        }
        v[offset + k] = x;
        if (x >= n && y >= m) {
          break outer;
        }
      }
    }
    return backtrack(a, b, trace, offset);
  }

  private static List<Edit> backtrack(List<String> a, List<String> b, List<int[]> trace, int off) {
    List<Edit> out = new ArrayList<>();
    int x = a.size();
    int y = b.size();
    for (int d = trace.size() - 1; d >= 0; d--) {
      int[] v = trace.get(d);
      int k = x - y;
      int prevK = (k == -d || (k != d && v[off + k - 1] < v[off + k + 1])) ? k + 1 : k - 1;
      int prevX = d == 0 ? 0 : v[off + prevK];
      int prevY = prevX - prevK;
      while (x > prevX && y > prevY) {
        out.add(new Edit(Op.EQUAL, a.get(--x)));
        y--;
      }
      if (d > 0) {
        if (x == prevX) {
          out.add(new Edit(Op.INSERT, b.get(--y)));
        } else {
          out.add(new Edit(Op.DELETE, a.get(--x)));
        }
      }
    }
    Collections.reverse(out);
    return out;
  }

  private static List<Edit> merge(List<Edit> edits) {
    List<Edit> out = new ArrayList<>();
    for (Edit e : edits) {
      if (!out.isEmpty() && out.getLast().op() == e.op()) {
        out.set(out.size() - 1, new Edit(e.op(), out.getLast().text() + e.text()));
      } else {
        out.add(e);
      }
    }
    return out;
  }
}
