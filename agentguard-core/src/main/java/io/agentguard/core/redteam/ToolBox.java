package io.agentguard.core.redteam;

import java.util.List;

/** The tools of one harness run and a way to call them (the real MCP servers, or a fake). */
public interface ToolBox {

  List<ExposedTool> tools();

  /** Calls {@code tool}; returns its text result. May throw: the harness reports the error. */
  String call(ExposedTool tool, String argumentsJson);
}
