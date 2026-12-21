package io.agentguard.core.graph;

import io.agentguard.core.capability.TaggedTool;
import io.agentguard.core.model.Capability;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the layered toxic-flow DAG. Layer 1 holds a copy of every UNTRUSTED_INPUT tool, layer 2 of
 * every PRIVATE_DATA tool, layer 3 of every EXTERNAL_SINK tool. Edges: SOURCE to all of layer 1,
 * every layer-1 copy to every layer-2 copy, every layer-2 copy to every layer-3 copy, layer 3 to
 * SINK (the LLM is the bus, so any tool can feed any other). A multi-capability tool appears in
 * several layers, so one tool can play several roles of a path (e.g. {@code read_inbox} as both
 * untrusted input and private data). Every SOURCE-SINK path therefore has exactly one vertex per
 * layer, passes a PRIVATE_DATA tool, and the graph is acyclic by construction.
 */
public final class LayeredGraphBuilder {

  public static final int UNTRUSTED_LAYER = 1;
  public static final int PRIVATE_LAYER = 2;
  public static final int SINK_LAYER = 3;

  /** Removal cost of tools the user marked essential. */
  public static final long ESSENTIAL_COST = 1000;

  private static final List<Capability> LAYERS =
      List.of(Capability.UNTRUSTED_INPUT, Capability.PRIVATE_DATA, Capability.EXTERNAL_SINK);

  /** The graph plus the tagged tools by tool id. */
  public record LayeredGraph(FlowGraph graph, Map<String, TaggedTool> tools) {
    public LayeredGraph {
      tools = Map.copyOf(tools);
    }
  }

  private LayeredGraphBuilder() {}

  public static LayeredGraph build(List<TaggedTool> tagged, Set<String> essential) {
    FlowGraph.Builder b = FlowGraph.builder();
    Map<String, TaggedTool> byId = new LinkedHashMap<>();
    List<List<Integer>> layers = new ArrayList<>();
    for (int i = 0; i < LAYERS.size(); i++) {
      Capability cap = LAYERS.get(i);
      List<Integer> layer = new ArrayList<>();
      for (TaggedTool t : tagged) {
        if (t.has(cap)) {
          long cost = essential.contains(t.toolId()) ? ESSENTIAL_COST : 1;
          layer.add(b.add(new FlowGraph.Vertex(t.toolId(), i + 1, t.confidence(cap), cost)));
          byId.put(t.toolId(), t);
        }
      }
      layers.add(layer);
    }
    layers.get(0).forEach(v -> b.edge(FlowGraph.SOURCE, v));
    connect(b, layers.get(0), layers.get(1));
    connect(b, layers.get(1), layers.get(2));
    layers.get(2).forEach(v -> b.edge(v, FlowGraph.SINK));
    return new LayeredGraph(b.build(), byId);
  }

  private static void connect(FlowGraph.Builder b, List<Integer> from, List<Integer> to) {
    for (int u : from) {
      for (int w : to) {
        b.edge(u, w);
      }
    }
  }
}
