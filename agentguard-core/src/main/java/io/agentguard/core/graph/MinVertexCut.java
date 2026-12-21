package io.agentguard.core.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Minimum-cost vertex cut between SOURCE and SINK via Dinic's max-flow. Node splitting: each vertex
 * v becomes {@code v_in -> v_out} with capacity cost(v); each edge {@code u -> w} becomes {@code
 * u_out -> w_in} with infinite capacity, so only vertices can be cut. By max-flow/min-cut the flow
 * value equals the cheapest cut; the cut is every v whose {@code v_in} is reachable from SOURCE in
 * the residual graph but whose {@code v_out} is not. Dinic runs in O(V^2 E).
 */
public final class MinVertexCut {

  /** Cut vertices, their total cost, and whether a finite cut exists at all. */
  public record Cut(long value, List<Integer> vertices, boolean finite) {
    public Cut {
      vertices = List.copyOf(vertices);
    }
  }

  private final int n;
  private final int src;
  private final int dst;
  private final int[] head;
  private final List<int[]> topo = new ArrayList<>(); // {to, next}
  private long[] cap = new long[16];
  private int[] level;
  private int[] iter;

  private MinVertexCut(FlowGraph g) {
    this.n = 2 * g.size();
    this.src = out(FlowGraph.SOURCE);
    this.dst = in(FlowGraph.SINK);
    this.head = new int[n];
    Arrays.fill(head, -1);
    for (int v = 0; v < g.size(); v++) {
      addEdge(in(v), out(v), g.vertex(v).cost());
      for (int w : g.successors(v)) {
        addEdge(out(v), in(w), FlowGraph.INFINITE_COST);
      }
    }
  }

  /** Computes the minimum vertex cut of {@code g}. */
  public static Cut compute(FlowGraph g) {
    MinVertexCut d = new MinVertexCut(g);
    long flow = d.maxFlow();
    if (flow >= FlowGraph.INFINITE_COST) {
      return new Cut(flow, List.of(), false);
    }
    boolean[] reach = d.residualReach();
    List<Integer> cut = new ArrayList<>();
    for (int v = 0; v < g.size(); v++) {
      if (!FlowGraph.isVirtual(v) && reach[in(v)] && !reach[out(v)]) {
        cut.add(v);
      }
    }
    return new Cut(flow, cut, true);
  }

  private static int in(int v) {
    return 2 * v;
  }

  private static int out(int v) {
    return 2 * v + 1;
  }

  private void addEdge(int from, int to, long capacity) {
    push(from, to, capacity);
    push(to, from, 0);
  }

  private void push(int from, int to, long capacity) {
    int e = topo.size();
    if (e == cap.length) {
      cap = Arrays.copyOf(cap, e * 2);
    }
    cap[e] = capacity;
    topo.add(new int[] {to, head[from]});
    head[from] = e;
  }

  private long maxFlow() {
    long flow = 0;
    while (bfsLevels()) {
      iter = head.clone();
      long f;
      while ((f = augment(src, FlowGraph.INFINITE_COST)) > 0) {
        flow = Saturating.add(flow, f);
        if (flow >= FlowGraph.INFINITE_COST) {
          return flow;
        }
      }
    }
    return flow;
  }

  private boolean bfsLevels() {
    level = new int[n];
    Arrays.fill(level, -1);
    level[src] = 0;
    ArrayDeque<Integer> q = new ArrayDeque<>(List.of(src));
    while (!q.isEmpty()) {
      int u = q.poll();
      for (int e = head[u]; e >= 0; e = topo.get(e)[1]) {
        int w = topo.get(e)[0];
        if (cap[e] > 0 && level[w] < 0) {
          level[w] = level[u] + 1;
          q.add(w);
        }
      }
    }
    return level[dst] >= 0;
  }

  /** Blocking-flow DFS along the level graph; {@code iter} skips saturated edges (Dinic). */
  private long augment(int u, long limit) {
    if (u == dst) {
      return limit;
    }
    for (; iter[u] >= 0; iter[u] = topo.get(iter[u])[1]) {
      int e = iter[u];
      int w = topo.get(e)[0];
      if (cap[e] > 0 && level[w] == level[u] + 1) {
        long pushed = augment(w, Math.min(limit, cap[e]));
        if (pushed > 0) {
          cap[e] -= pushed;
          cap[e ^ 1] += pushed;
          return pushed;
        }
      }
    }
    return 0;
  }

  private boolean[] residualReach() {
    boolean[] seen = new boolean[n];
    ArrayDeque<Integer> q = new ArrayDeque<>(List.of(src));
    seen[src] = true;
    while (!q.isEmpty()) {
      int u = q.poll();
      for (int e = head[u]; e >= 0; e = topo.get(e)[1]) {
        int w = topo.get(e)[0];
        if (cap[e] > 0 && !seen[w]) {
          seen[w] = true;
          q.add(w);
        }
      }
    }
    return seen;
  }
}
