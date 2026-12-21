package io.agentguard.core.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.jgrapht.alg.flow.PushRelabelMFImpl;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jgrapht.graph.SimpleDirectedWeightedGraph;

/** Algorithms checked against brute force and against JGraphT (test-scope oracle only). */
class GraphPropertiesTest {

  /**
   * Random DAG: {@code internal} tool vertices in index order; edges only go forward, so the graph
   * is acyclic. No direct SOURCE->SINK edge, so a finite vertex cut always exists.
   */
  static FlowGraph randomDag(int internal, long seed, double density) {
    Random rnd = new Random(seed);
    FlowGraph.Builder b = FlowGraph.builder();
    for (int i = 0; i < internal; i++) {
      b.add(new FlowGraph.Vertex("s/t" + i, 1, 1.0, 1 + rnd.nextInt(3)));
    }
    for (int i = 2; i < internal + 2; i++) {
      if (rnd.nextDouble() < density) {
        b.edge(FlowGraph.SOURCE, i);
      }
      if (rnd.nextDouble() < density) {
        b.edge(i, FlowGraph.SINK);
      }
      for (int j = i + 1; j < internal + 2; j++) {
        if (rnd.nextDouble() < density) {
          b.edge(i, j);
        }
      }
    }
    return b.build();
  }

  @Property(tries = 300, seed = "4")
  void dpCount_equalsDfsCount(
      @ForAll @IntRange(min = 1, max = 10) int internal, @ForAll long seed) {
    FlowGraph g = randomDag(internal, seed, 0.45);
    long dfs = PathEnumerator.enumerate(g, Integer.MAX_VALUE).paths().size();
    assertThat(PathCounter.count(g)).isEqualTo(dfs);
  }

  @Property(tries = 300, seed = "4")
  void throughCounts_equalDfsPathsContainingVertex(
      @ForAll @IntRange(min = 1, max = 10) int internal, @ForAll long seed) {
    FlowGraph g = randomDag(internal, seed, 0.45);
    long[] through = PathCounter.through(g);
    var paths = PathEnumerator.enumerate(g, Integer.MAX_VALUE).paths();
    for (int v = 2; v < g.size(); v++) {
      final int vertex = v;
      long expected =
          paths.stream().filter(p -> java.util.Arrays.stream(p).anyMatch(x -> x == vertex)).count();
      assertThat(through[v]).as("vertex %d", v).isEqualTo(expected);
    }
  }

  @Property(tries = 300, seed = "4")
  void dinicCut_equalsBruteForceMinimum(
      @ForAll @IntRange(min = 1, max = 8) int internal, @ForAll long seed) {
    FlowGraph g = randomDag(internal, seed, 0.4);
    assertThat(MinVertexCut.compute(g).value()).isEqualTo(bruteForceMinCut(g));
  }

  @Property(tries = 300, seed = "4")
  void dinicCut_removesEveryPath_andCostsItsValue(
      @ForAll @IntRange(min = 1, max = 8) int internal, @ForAll long seed) {
    FlowGraph g = randomDag(internal, seed, 0.4);
    MinVertexCut.Cut cut = MinVertexCut.compute(g);
    Set<String> ids = new HashSet<>();
    long cost = 0;
    for (int v : cut.vertices()) {
      ids.add(g.vertex(v).toolId());
      cost += g.vertex(v).cost();
    }
    assertThat(PathCounter.count(g.without(ids))).isZero();
    assertThat(cost).isEqualTo(cut.value());
  }

  @Property(tries = 200, seed = "4")
  void dinicValue_equalsJGraphTMaxFlow(
      @ForAll @IntRange(min = 1, max = 10) int internal, @ForAll long seed) {
    FlowGraph g = randomDag(internal, seed, 0.4);
    assertThat((double) MinVertexCut.compute(g).value()).isEqualTo(jgraphtMaxFlow(g));
  }

  /** Cheapest subset of tool vertices whose removal disconnects SOURCE from SINK (2^n subsets). */
  private static long bruteForceMinCut(FlowGraph g) {
    int n = g.size() - 2;
    long best = Long.MAX_VALUE;
    for (int mask = 0; mask < (1 << n); mask++) {
      Set<String> removed = new HashSet<>();
      long cost = 0;
      for (int i = 0; i < n; i++) {
        if ((mask & (1 << i)) != 0) {
          removed.add(g.vertex(i + 2).toolId());
          cost += g.vertex(i + 2).cost();
        }
      }
      if (cost < best && PathCounter.count(g.without(removed)) == 0) {
        best = cost;
      }
    }
    return best;
  }

  /** The same node-split network in JGraphT, solved with its push-relabel implementation. */
  private static double jgraphtMaxFlow(FlowGraph g) {
    double inf = 1e9;
    var net =
        new SimpleDirectedWeightedGraph<Integer, DefaultWeightedEdge>(DefaultWeightedEdge.class);
    for (int v = 0; v < g.size(); v++) {
      net.addVertex(2 * v);
      net.addVertex(2 * v + 1);
    }
    for (int v = 0; v < g.size(); v++) {
      double cost = FlowGraph.isVirtual(v) ? inf : g.vertex(v).cost();
      net.setEdgeWeight(net.addEdge(2 * v, 2 * v + 1), cost);
      for (int w : g.successors(v)) {
        net.setEdgeWeight(net.addEdge(2 * v + 1, 2 * w), inf);
      }
    }
    return new PushRelabelMFImpl<>(net)
        .getMaximumFlowValue(2 * FlowGraph.SOURCE + 1, 2 * FlowGraph.SINK);
  }
}
