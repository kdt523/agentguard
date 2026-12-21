package io.agentguard.core.graph;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.ToDoubleFunction;

/**
 * Top-K paths by risk with a min-heap of size K: O(P log K) for P paths instead of sorting all of
 * them. Ties are broken by the vertex sequence so the result is deterministic.
 */
public final class PathRanker {

  /** A path (vertex indices) with its risk. */
  public record Ranked(int[] path, double risk) {
    public Ranked {
      path = path.clone();
    }

    @Override
    public int[] path() {
      return path.clone();
    }
  }

  /** Highest risk first, then lexicographically smaller path first. */
  static final Comparator<Ranked> BEST_FIRST =
      Comparator.comparingDouble(Ranked::risk)
          .reversed()
          .thenComparing(Ranked::path, Arrays::compare);

  private PathRanker() {}

  public static List<Ranked> topK(List<int[]> paths, ToDoubleFunction<int[]> risk, int k) {
    if (k <= 0) {
      return List.of();
    }
    PriorityQueue<Ranked> heap = new PriorityQueue<>(BEST_FIRST.reversed());
    for (int[] p : paths) {
      heap.add(new Ranked(p, risk.applyAsDouble(p)));
      if (heap.size() > k) {
        heap.poll();
      }
    }
    List<Ranked> out = new ArrayList<>(heap);
    out.sort(BEST_FIRST);
    return out;
  }
}
