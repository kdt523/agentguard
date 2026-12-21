package io.agentguard.core.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * Immutable directed graph for flow analysis. Vertex {@link #SOURCE} (0) and {@link #SINK} (1) are
 * virtual; every other vertex is a copy of a tool in one layer. The same tool may appear in several
 * vertices (one per layer it qualifies for).
 */
public final class FlowGraph {

  public static final int SOURCE = 0;
  public static final int SINK = 1;

  /** Cost that makes a vertex practically uncuttable (virtual vertices). */
  public static final long INFINITE_COST = Long.MAX_VALUE / 4;

  /** One vertex: the tool it stands for, its layer, the capability confidence and removal cost. */
  public record Vertex(String toolId, int layer, double confidence, long cost) {
    public Vertex {
      Objects.requireNonNull(toolId, "toolId");
    }
  }

  private final List<Vertex> vertices;
  private final int[][] successors;

  private FlowGraph(List<Vertex> vertices, int[][] successors) {
    this.vertices = List.copyOf(vertices);
    this.successors = successors;
  }

  public static Builder builder() {
    return new Builder();
  }

  public int size() {
    return vertices.size();
  }

  public Vertex vertex(int v) {
    return vertices.get(v);
  }

  /** Successors of {@code v} (a defensive copy). */
  public int[] successors(int v) {
    return successors[v].clone();
  }

  /** True for SOURCE and SINK. */
  public static boolean isVirtual(int v) {
    return v == SOURCE || v == SINK;
  }

  /** Number of edges. */
  public int edgeCount() {
    return Arrays.stream(successors).mapToInt(s -> s.length).sum();
  }

  /** Distinct tool ids of all non-virtual vertices, in vertex order. */
  public Set<String> toolIds() {
    Set<String> ids = new LinkedHashSet<>();
    for (int v = 2; v < size(); v++) {
      ids.add(vertices.get(v).toolId());
    }
    return ids;
  }

  /**
   * The same graph with every vertex of the given tools isolated (all its edges dropped). Vertex
   * indices are unchanged, so results stay comparable.
   */
  public FlowGraph without(Set<String> toolIds) {
    return keeping(v -> isVirtual(v) || !toolIds.contains(vertices.get(v).toolId()));
  }

  FlowGraph keeping(IntPredicate keep) {
    int[][] succ = new int[size()][];
    for (int v = 0; v < size(); v++) {
      succ[v] = keep.test(v) ? Arrays.stream(successors[v]).filter(keep).toArray() : new int[0];
    }
    return new FlowGraph(vertices, succ);
  }

  /** Topological order (Kahn); empty when the graph has a cycle. */
  public List<Integer> topologicalOrder() {
    int[] indegree = new int[size()];
    for (int[] s : successors) {
      for (int w : s) {
        indegree[w]++;
      }
    }
    Deque<Integer> ready = new ArrayDeque<>();
    for (int v = 0; v < size(); v++) {
      if (indegree[v] == 0) {
        ready.add(v);
      }
    }
    List<Integer> order = new ArrayList<>(size());
    while (!ready.isEmpty()) {
      int v = ready.poll();
      order.add(v);
      for (int w : successors[v]) {
        if (--indegree[w] == 0) {
          ready.add(w);
        }
      }
    }
    return order.size() == size() ? order : List.of();
  }

  /** True when the graph has no directed cycle. */
  public boolean isAcyclic() {
    return !topologicalOrder().isEmpty();
  }

  /** Accumulates vertices and edges; SOURCE and SINK are created up front. */
  public static final class Builder {
    private final List<Vertex> vertices = new ArrayList<>();
    private final List<Set<Integer>> edges = new ArrayList<>();

    private Builder() {
      add(new Vertex("SOURCE", 0, 1.0, INFINITE_COST));
      add(new Vertex("SINK", Integer.MAX_VALUE, 1.0, INFINITE_COST));
    }

    /** Adds a vertex and returns its index. */
    public int add(Vertex v) {
      vertices.add(v);
      edges.add(new LinkedHashSet<>());
      return vertices.size() - 1;
    }

    /** Adds edge {@code from -> to}; duplicates and self-loops are ignored. */
    public Builder edge(int from, int to) {
      if (from != to) {
        edges.get(from).add(to);
      }
      return this;
    }

    public FlowGraph build() {
      int[][] succ = new int[vertices.size()][];
      for (int v = 0; v < succ.length; v++) {
        succ[v] = edges.get(v).stream().mapToInt(Integer::intValue).toArray();
      }
      return new FlowGraph(vertices, succ);
    }
  }
}
