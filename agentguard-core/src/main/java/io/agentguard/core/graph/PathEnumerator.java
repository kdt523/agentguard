package io.agentguard.core.graph;

import java.util.ArrayList;
import java.util.List;

/**
 * Enumerates simple SOURCE-to-SINK paths by depth-first search, stopping at {@code maxPaths}. Each
 * path costs O(V + E) to find; in the layered toxic-flow graph there are at most |L1|*|L2|*|L3|
 * paths, which is why the cap (and {@link PathCounter} for exact totals) exist.
 */
public final class PathEnumerator {

  /** Default cap on enumerated paths. */
  public static final int DEFAULT_MAX_PATHS = 10_000;

  /** Enumerated paths (vertex indices, SOURCE and SINK excluded) and whether the cap was hit. */
  public record Result(List<int[]> paths, boolean truncated) {
    public Result {
      paths = List.copyOf(paths);
    }
  }

  private PathEnumerator() {}

  public static Result enumerate(FlowGraph g, int maxPaths) {
    List<int[]> out = new ArrayList<>();
    boolean[] onPath = new boolean[g.size()];
    int[] stack = new int[g.size()];
    boolean truncated = dfs(g, FlowGraph.SOURCE, 0, stack, onPath, out, maxPaths);
    return new Result(out, truncated);
  }

  /** Returns true when the cap was reached. */
  private static boolean dfs(
      FlowGraph g, int v, int depth, int[] stack, boolean[] onPath, List<int[]> out, int max) {
    if (v == FlowGraph.SINK) {
      if (out.size() >= max) {
        return true;
      }
      int[] path = new int[depth - 1];
      System.arraycopy(stack, 1, path, 0, depth - 1);
      out.add(path);
      return false;
    }
    onPath[v] = true;
    stack[depth] = v;
    for (int w : g.successors(v)) {
      if (!onPath[w] && dfs(g, w, depth + 1, stack, onPath, out, max)) {
        onPath[v] = false;
        return true;
      }
    }
    onPath[v] = false;
    return false;
  }
}
