package io.agentguard.core.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.agentguard.core.model.GreedyStep;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Hand-built graphs with hand-computed answers.
 *
 * <pre>
 * diamond:  SOURCE -> a, SOURCE -> b, a -> c, b -> c, a -> d, c -> SINK, d -> SINK
 * paths:    a-c, a-d, b-c  (3);  through: a=2, b=1, c=2, d=1
 * costs:    a=1, b=1, c=5, d=5  =>  unique minimum vertex cut {a, b}, value 2
 * </pre>
 */
class GraphAlgorithmsTest {

  private static final int A = 2;
  private static final int B = 3;
  private static final int C = 4;
  private static final int D = 5;

  static FlowGraph diamond() {
    FlowGraph.Builder b = FlowGraph.builder();
    b.add(new FlowGraph.Vertex("s/a", 1, 0.9, 1));
    b.add(new FlowGraph.Vertex("s/b", 1, 0.8, 1));
    b.add(new FlowGraph.Vertex("s/c", 2, 0.7, 5));
    b.add(new FlowGraph.Vertex("s/d", 2, 0.6, 5));
    return b.edge(FlowGraph.SOURCE, A)
        .edge(FlowGraph.SOURCE, B)
        .edge(A, C)
        .edge(B, C)
        .edge(A, D)
        .edge(C, FlowGraph.SINK)
        .edge(D, FlowGraph.SINK)
        .build();
  }

  @Test
  void count_diamond_isThree() {
    assertThat(PathCounter.count(diamond())).isEqualTo(3);
  }

  @Test
  void through_diamond_matchesHandCount() {
    long[] t = PathCounter.through(diamond());
    assertThat(new long[] {t[A], t[B], t[C], t[D]}).containsExactly(2, 1, 2, 1);
  }

  @Test
  void enumerate_diamond_findsAllThreePaths() {
    List<String> paths =
        PathEnumerator.enumerate(diamond(), 100).paths().stream().map(Arrays::toString).toList();
    assertThat(paths).containsExactlyInAnyOrder("[2, 4]", "[2, 5]", "[3, 4]");
  }

  @Test
  void enumerate_capReached_isTruncated() {
    PathEnumerator.Result r = PathEnumerator.enumerate(diamond(), 2);
    assertThat(r.paths()).hasSize(2);
    assertThat(r.truncated()).isTrue();
  }

  @Test
  void enumerate_exactlyAtCap_isNotTruncated() {
    assertThat(PathEnumerator.enumerate(diamond(), 3).truncated()).isFalse();
  }

  @Test
  void minCut_diamond_picksCheapVertices() {
    MinVertexCut.Cut cut = MinVertexCut.compute(diamond());
    assertThat(cut.value()).isEqualTo(2);
    assertThat(cut.vertices()).containsExactly(A, B);
    assertThat(cut.finite()).isTrue();
  }

  @Test
  void minCut_directSourceToSinkEdge_hasNoFiniteCut() {
    FlowGraph g = FlowGraph.builder().edge(FlowGraph.SOURCE, FlowGraph.SINK).build();
    assertThat(MinVertexCut.compute(g).finite()).isFalse();
  }

  @Test
  void minCut_noPaths_isEmptyAndZero() {
    FlowGraph.Builder b = FlowGraph.builder();
    b.add(new FlowGraph.Vertex("s/a", 1, 1, 1));
    MinVertexCut.Cut cut = MinVertexCut.compute(b.edge(FlowGraph.SOURCE, 2).build());
    assertThat(cut.value()).isZero();
    assertThat(cut.vertices()).isEmpty();
  }

  @Test
  void without_removesAllPathsThroughTool() {
    FlowGraph g = diamond().without(Set.of("s/a"));
    assertThat(PathCounter.count(g)).isEqualTo(1);
    assertThat(g.size()).isEqualTo(diamond().size());
  }

  @Test
  void greedy_diamond_removesMostCentralFirst() {
    // a and c both lie on 2 of 3 paths; ties go to the smaller id (s/a). Then b or c remain:
    // after a only b-c is left, through(b)=through(c)=1, tie -> s/b.
    List<GreedyStep> steps = GreedyCut.run(diamond(), 5, Set.of());
    assertThat(steps)
        .extracting(GreedyStep::toolId, GreedyStep::pathsRemaining)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("s/a", 1L),
            org.assertj.core.groups.Tuple.tuple("s/b", 0L));
    assertThat(steps.get(1).fractionRemoved()).isEqualTo(1.0);
  }

  @Test
  void greedy_excludedTool_isNeverRemoved() {
    assertThat(GreedyCut.run(diamond(), 5, Set.of("s/a")))
        .extracting(GreedyStep::toolId)
        .doesNotContain("s/a");
  }

  @Test
  void topologicalOrder_cycle_isEmptyAndCountingRefuses() {
    FlowGraph.Builder b = FlowGraph.builder();
    b.add(new FlowGraph.Vertex("s/x", 1, 1, 1));
    b.add(new FlowGraph.Vertex("s/y", 1, 1, 1));
    FlowGraph g = b.edge(FlowGraph.SOURCE, 2).edge(2, 3).edge(3, 2).edge(3, FlowGraph.SINK).build();
    assertThat(g.isAcyclic()).isFalse();
    assertThatThrownBy(() -> PathCounter.count(g)).hasMessageContaining("condense");
  }

  @Test
  void condense_cycle_becomesOneVertexWithSummedCost() {
    FlowGraph.Builder b = FlowGraph.builder();
    b.add(new FlowGraph.Vertex("s/x", 1, 0.9, 1));
    b.add(new FlowGraph.Vertex("s/y", 1, 0.5, 2));
    FlowGraph g = b.edge(FlowGraph.SOURCE, 2).edge(2, 3).edge(3, 2).edge(3, FlowGraph.SINK).build();
    FlowGraph c = StronglyConnectedComponents.condense(g);
    assertThat(c.isAcyclic()).isTrue();
    assertThat(c.size()).isEqualTo(3);
    assertThat(c.vertex(2))
        .satisfies(v -> assertThat(v.toolId()).isEqualTo("s/x+s/y"))
        .satisfies(v -> assertThat(v.cost()).isEqualTo(3))
        .satisfies(v -> assertThat(v.confidence()).isEqualTo(0.5));
    assertThat(PathCounter.count(c)).isEqualTo(1);
  }

  @Test
  void scc_dag_hasOnlySingletonComponents() {
    assertThat(StronglyConnectedComponents.of(diamond())).allMatch(c -> c.size() == 1).hasSize(6);
  }

  @Test
  void condense_sinkOnCycle_rejected() {
    FlowGraph g = FlowGraph.builder().edge(FlowGraph.SOURCE, 1).edge(1, 0).build();
    assertThatThrownBy(() -> StronglyConnectedComponents.condense(g))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void saturating_neverOverflows() {
    assertThat(
            List.of(
                Saturating.add(Long.MAX_VALUE, 1),
                Saturating.multiply(Long.MAX_VALUE / 2, 3),
                Saturating.multiply(0, Long.MAX_VALUE),
                Saturating.add(2, 3),
                Saturating.multiply(4, 5)))
        .containsExactly(Long.MAX_VALUE, Long.MAX_VALUE, 0L, 5L, 20L);
  }

  @Test
  void count_hugeLayeredGraph_saturates() {
    // 2^64 paths: 64 layers of two vertices each, fully connected layer to layer.
    FlowGraph.Builder b = FlowGraph.builder();
    int[] prev = {FlowGraph.SOURCE};
    for (int layer = 0; layer < 64; layer++) {
      int x = b.add(new FlowGraph.Vertex("s/x" + layer, layer, 1, 1));
      int y = b.add(new FlowGraph.Vertex("s/y" + layer, layer, 1, 1));
      for (int p : prev) {
        b.edge(p, x).edge(p, y);
      }
      prev = new int[] {x, y};
    }
    for (int p : prev) {
      b.edge(p, FlowGraph.SINK);
    }
    assertThat(PathCounter.count(b.build())).isEqualTo(Long.MAX_VALUE);
  }

  @Test
  void ranker_topK_returnsHighestRiskDeterministically() {
    List<int[]> paths = List.of(new int[] {1}, new int[] {2}, new int[] {3}, new int[] {4});
    double[] risk = {0, 0.2, 0.9, 0.9, 0.1};
    var top = PathRanker.topK(paths, p -> risk[p[0]], 2);
    assertThat(top).extracting(r -> r.path()[0]).containsExactly(2, 3);
    assertThat(PathRanker.topK(paths, p -> 1.0, 0)).isEmpty();
  }

  @Test
  void graph_accessors() {
    FlowGraph g = diamond();
    assertThat(g.edgeCount()).isEqualTo(7);
    assertThat(g.toolIds()).containsExactly("s/a", "s/b", "s/c", "s/d");
    assertThat(FlowGraph.isVirtual(FlowGraph.SINK)).isTrue();
    int[] succ = g.successors(FlowGraph.SOURCE);
    succ[0] = 99;
    assertThat(g.successors(FlowGraph.SOURCE)[0]).isNotEqualTo(99);
  }
}
