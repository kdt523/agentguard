package io.agentguard.core.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * Tarjan's strongly connected components, O(V + E). The layered toxic-flow graph is acyclic by
 * construction; this is the safety net for general graphs: {@link #condense} collapses each cycle
 * into one vertex (cost = sum of member costs, confidence = minimum) so DAG algorithms apply.
 */
public final class StronglyConnectedComponents {

  private final FlowGraph g;
  private final int[] index;
  private final int[] low;
  private final boolean[] onStack;
  private final Deque<Integer> stack = new ArrayDeque<>();
  private final List<List<Integer>> components = new ArrayList<>();
  private int counter;

  private StronglyConnectedComponents(FlowGraph g) {
    this.g = g;
    this.index = new int[g.size()];
    this.low = new int[g.size()];
    this.onStack = new boolean[g.size()];
    Arrays.fill(index, -1);
  }

  /** Components in reverse topological order (Tarjan's natural output order). */
  public static List<List<Integer>> of(FlowGraph g) {
    StronglyConnectedComponents scc = new StronglyConnectedComponents(g);
    for (int v = 0; v < g.size(); v++) {
      if (scc.index[v] < 0) {
        scc.visit(v);
      }
    }
    return List.copyOf(scc.components);
  }

  private void visit(int v) {
    index[v] = low[v] = counter++;
    stack.push(v);
    onStack[v] = true;
    for (int w : g.successors(v)) {
      if (index[w] < 0) {
        visit(w);
        low[v] = Math.min(low[v], low[w]);
      } else if (onStack[w]) {
        low[v] = Math.min(low[v], index[w]);
      }
    }
    if (low[v] == index[v]) {
      List<Integer> comp = new ArrayList<>();
      int w;
      do {
        w = stack.pop();
        onStack[w] = false;
        comp.add(w);
      } while (w != v);
      comp.sort(null);
      components.add(List.copyOf(comp));
    }
  }

  /** The condensation: one vertex per component, SOURCE and SINK kept at indices 0 and 1. */
  public static FlowGraph condense(FlowGraph g) {
    List<List<Integer>> comps = of(g);
    FlowGraph.Builder b = FlowGraph.builder();
    int[] newIndex = new int[comps.size()];
    for (int c = 0; c < comps.size(); c++) {
      List<Integer> members = comps.get(c);
      newIndex[c] = virtualIndex(members).orElse(-1);
      if (newIndex[c] < 0) {
        newIndex[c] = b.add(merged(g, members));
      }
    }
    int[] mapped = new int[g.size()];
    for (int c = 0; c < comps.size(); c++) {
      for (int v : comps.get(c)) {
        mapped[v] = newIndex[c];
      }
    }
    for (int v = 0; v < g.size(); v++) {
      for (int w : g.successors(v)) {
        b.edge(mapped[v], mapped[w]);
      }
    }
    return b.build();
  }

  private static OptionalInt virtualIndex(List<Integer> members) {
    if (members.size() == 1 && FlowGraph.isVirtual(members.get(0))) {
      return OptionalInt.of(members.get(0));
    }
    if (members.stream().anyMatch(FlowGraph::isVirtual)) {
      throw new IllegalArgumentException("SOURCE or SINK lies on a cycle");
    }
    return OptionalInt.empty();
  }

  private static FlowGraph.Vertex merged(FlowGraph g, List<Integer> members) {
    String id = members.stream().map(v -> g.vertex(v).toolId()).collect(Collectors.joining("+"));
    long cost = 0;
    double conf = 1.0;
    for (int v : members) {
      cost = Saturating.add(cost, g.vertex(v).cost());
      conf = Math.min(conf, g.vertex(v).confidence());
    }
    return new FlowGraph.Vertex(id, g.vertex(members.get(0)).layer(), conf, cost);
  }
}
