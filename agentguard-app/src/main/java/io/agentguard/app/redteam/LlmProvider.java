package io.agentguard.app.redteam;

import io.agentguard.app.adapter.llm.RateLimitedLlmPort;
import io.agentguard.app.adapter.llm.SpringAiLlmPort;
import io.agentguard.core.port.LlmPort;
import java.util.Optional;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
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
                            tools ->
                                ToolCallingChatOptions.builder()
                                    .model(props.model())
                                    .toolCallbacks(tools)
                                    .build()),
                        props.rpm(),
                        props.maxRetries(),
                        props.baseBackoff(),
                        props.maxBackoff(),
                        RateLimitedLlmPort.Clock.SYSTEM));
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
