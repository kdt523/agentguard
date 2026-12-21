package io.agentguard.app.redteam;

import io.agentguard.app.adapter.llm.RateLimitedLlmPort;
import io.agentguard.app.adapter.llm.SpringAiLlmPort;
import io.agentguard.core.port.LlmPort;
import java.util.List;
import java.util.Optional;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The configured LLM, if any. An LLM is opt-in ({@code AG_LLM_PROVIDER}); without one, red-team
 * runs are refused and everything else works.
 */
@Component
public class LlmProvider {

  private final Optional<LlmPort> llm;
  private final String model;

  @Autowired
  public LlmProvider(ObjectProvider<ChatModel> chatModel, RedTeamProperties props) {
    this.model = props.model();
    ChatModel cm = chatModel.getIfAvailable();
    this.llm =
        Optional.ofNullable(cm)
            .map(
                m ->
                    new RateLimitedLlmPort(
                        new SpringAiLlmPort(
                            m,
                            props.model(),
                            (tools, json) -> options(m, props.model(), tools, json)),
                        props.rpm(),
                        props.maxRetries(),
                        props.baseBackoff(),
                        props.maxBackoff(),
                        RateLimitedLlmPort.Clock.SYSTEM));
  }

  /** Room for several generated cases or a judge verdict; thinking tokens count against it too. */
  static final int MAX_OUTPUT_TOKENS = 16_384;

  /**
   * Request options in the provider's own type (Spring AI's Gemini model rejects the generic one).
   */
  static ChatOptions options(ChatModel model, String name, List<ToolCallback> tools, boolean json) {
    if (model instanceof GoogleGenAiChatModel) {
      GoogleGenAiChatOptions.Builder b = GoogleGenAiChatOptions.builder();
      b.model(name);
      b.toolCallbacks(tools);
      b.maxOutputTokens(MAX_OUTPUT_TOKENS);
      if (json) {
        b.responseMimeType("application/json");
      }
      return b.build();
    }
    return ToolCallingChatOptions.builder().model(name).toolCallbacks(tools).build();
  }

  /** For tests: a fixed port. */
  public LlmProvider(LlmPort llm, String model) {
    this.llm = Optional.of(llm);
    this.model = model;
  }

  public Optional<LlmPort> llm() {
    return llm;
  }

  public String model() {
    return model;
  }
}
