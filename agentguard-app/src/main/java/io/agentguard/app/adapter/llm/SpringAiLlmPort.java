package io.agentguard.app.adapter.llm;

import io.agentguard.core.port.ChatMessage;
import io.agentguard.core.port.ChatTurn;
import io.agentguard.core.port.LlmPort;
import io.agentguard.core.port.ToolCall;
import io.agentguard.core.port.ToolSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * {@link LlmPort} over a Spring AI {@link ChatModel} (Gemini by default). Tool calls are only
 * <em>declared</em> to the model: Spring AI 2's chat models return requested calls without running
 * them, and the red-team harness runs them itself against the real MCP servers. Provider metadata
 * on assistant messages (Gemini thought signatures) is carried through {@link ChatTurn#metadata()}.
 */
public final class SpringAiLlmPort implements LlmPort {

  private static final tools.jackson.databind.json.JsonMapper JSON =
      tools.jackson.databind.json.JsonMapper.builder().build();

  static final String EMPTY_SCHEMA = "{\"type\":\"object\",\"properties\":{}}";

  private final ChatModel model;
  private final BiFunction<List<ToolCallback>, Boolean, ChatOptions> options;
  private final String modelName;

  /**
   * @param options builds the provider's options for a request from the tools to declare and
   *     whether a JSON answer is wanted; it fixes the model name
   */
  public SpringAiLlmPort(
      ChatModel model,
      String modelName,
      BiFunction<List<ToolCallback>, Boolean, ChatOptions> options) {
    this.model = model;
    this.modelName = modelName;
    this.options = options;
  }

  public String modelName() {
    return modelName;
  }

  @Override
  public <T> T structured(String system, String user, Class<T> type) {
    BeanOutputConverter<T> converter = new BeanOutputConverter<>(type);
    Prompt prompt =
        new Prompt(
            List.of(
                new SystemMessage(system), new UserMessage(user + "\n\n" + converter.getFormat())),
            options.apply(List.of(), true));
    ChatResponse response = model.call(prompt);
    String text = text(response);
    try {
      if (text.isBlank()) {
        throw new IllegalStateException("empty answer");
      }
      return converter.convert(text);
    } catch (RuntimeException e) {
      throw new LlmOutputException(
          "unusable structured answer from "
              + modelName
              + " (finish reason "
              + finishReason(response)
              + "): "
              + (text.length() > 300 ? text.substring(0, 300) + "…" : text),
          e);
    }
  }

  @Override
  public ChatTurn chatWithTools(List<ChatMessage> history, List<ToolSpec> tools) {
    List<ToolCallback> declared = tools.stream().map(SpringAiLlmPort::declaration).toList();
    ChatResponse response =
        model.call(new Prompt(messages(history), options.apply(declared, false)));
    if (response == null || response.getResult() == null) {
      return new ChatTurn("", List.of());
    }
    AssistantMessage out = response.getResult().getOutput();
    List<ToolCall> calls =
        out.getToolCalls().stream()
            .map(c -> new ToolCall(c.id(), c.name(), c.arguments()))
            .toList();
    return new ChatTurn(out.getText(), calls, nonNull(out.getMetadata()));
  }

  /** Our history as Spring AI messages; consecutive tool results become one response message. */
  static List<Message> messages(List<ChatMessage> history) {
    List<Message> out = new ArrayList<>();
    List<ToolResponseMessage.ToolResponse> pending = new ArrayList<>();
    for (ChatMessage m : history) {
      if (m.role() != ChatMessage.Role.TOOL && !pending.isEmpty()) {
        out.add(ToolResponseMessage.builder().responses(List.copyOf(pending)).build());
        pending.clear();
      }
      switch (m.role()) {
        case SYSTEM -> out.add(new SystemMessage(m.content()));
        case USER -> out.add(new UserMessage(m.content()));
        case ASSISTANT ->
            out.add(
                AssistantMessage.builder()
                    .content(m.content())
                    .properties(new HashMap<>(m.metadata()))
                    .toolCalls(
                        m.toolCalls().stream()
                            .map(
                                c ->
                                    new AssistantMessage.ToolCall(
                                        c.id(), "function", c.toolName(), c.argumentsJson()))
                            .toList())
                    .build());
        case TOOL ->
            pending.add(
                new ToolResponseMessage.ToolResponse(
                    m.toolCallId(), m.toolName(), asJsonResult(m.content())));
      }
    }
    if (!pending.isEmpty()) {
      out.add(ToolResponseMessage.builder().responses(List.copyOf(pending)).build());
    }
    return out;
  }

  /**
   * Tool results as a JSON object: Spring AI's Gemini adapter parses response data as JSON, and MCP
   * tools return plain text.
   */
  static String asJsonResult(String text) {
    return JSON.writeValueAsString(Map.of("result", text == null ? "" : text));
  }

  static ToolCallback declaration(ToolSpec spec) {
    ToolDefinition def =
        new DefaultToolDefinition(
            spec.name(),
            // Spring AI rejects an empty description; the name is the most neutral stand-in
            spec.description() == null || spec.description().isBlank()
                ? spec.name()
                : spec.description(),
            spec.inputSchemaJson() == null || spec.inputSchemaJson().isBlank()
                ? EMPTY_SCHEMA
                : spec.inputSchemaJson());
    return new ToolCallback() {
      @Override
      public ToolDefinition getToolDefinition() {
        return def;
      }

      @Override
      public String call(String toolInput) {
        throw new UnsupportedOperationException("tools are executed by the AgentGuard harness");
      }
    };
  }

  private static String finishReason(ChatResponse r) {
    return r == null || r.getResult() == null || r.getResult().getMetadata() == null
        ? "unknown"
        : String.valueOf(r.getResult().getMetadata().getFinishReason());
  }

  private static String text(ChatResponse r) {
    return r == null || r.getResult() == null || r.getResult().getOutput().getText() == null
        ? ""
        : r.getResult().getOutput().getText();
  }

  private static Map<String, Object> nonNull(Map<String, Object> m) {
    Map<String, Object> out = new HashMap<>();
    if (m != null) {
      m.forEach(
          (k, v) -> {
            if (k != null && v != null) {
              out.put(k, v);
            }
          });
    }
    return out;
  }
}
