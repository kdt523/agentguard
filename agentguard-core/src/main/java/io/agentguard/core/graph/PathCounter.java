package io.agentguard.core.graph;

import java.util.List;

/**
 * Counts SOURCE-to-SINK paths without enumerating them: dynamic programming over a topological
 * order. {@code forward[v]} = paths SOURCE..v, {@code backward[v]} = paths v..SINK, so {@code
 * forward[v] * backward[v]} = paths through v. O(V + E). Counts saturate at {@link Long#MAX_VALUE}.
 */
public final class PathCounter {

  private PathCounter() {}

  /** Number of SOURCE-to-SINK paths. */
  public static long count(FlowGraph g) {
    return forward(g)[FlowGraph.SINK];
  }

  /** Paths from SOURCE to each vertex. */
  public static long[] forward(FlowGraph g) {
    long[] f = new long[g.size()];
    f[FlowGraph.SOURCE] = 1;
    for (int v : order(g)) {
      for (int w : g.successors(v)) {
        f[w] = Saturating.add(f[w], f[v]);
      }
    }
    return f;
  }

  /** Paths from each vertex to SINK. */
  public static long[] backward(FlowGraph g) {
    long[] b = new long[g.size()];
    b[FlowGraph.SINK] = 1;
    List<Integer> order = order(g);
    for (int i = order.size() - 1; i >= 0; i--) {
      int v = order.get(i);
      for (int w : g.successors(v)) {
        b[v] = Saturating.add(b[v], b[w]);
      }
    }
    return b;
  }

  /** SOURCE-to-SINK paths passing through each vertex. */
  public static long[] through(FlowGraph g) {
    long[] f = forward(g);
    long[] b = backward(g);
    long[] t = new long[g.size()];
    for (int v = 0; v < t.length; v++) {
      t[v] = Saturating.multiply(f[v], b[v]);
    }
    return t;
  }

  private static List<Integer> order(FlowGraph g) {
    List<Integer> order = g.topologicalOrder();
    if (order.isEmpty()) {
      throw new IllegalArgumentException(
          "path counting needs a DAG; condense cycles first (StronglyConnectedComponents)");
    }
    return order;
  }
}
