package io.agentguard.app.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.agentguard.core.port.ChatMessage;
import io.agentguard.core.port.ChatTurn;
import io.agentguard.core.port.ToolCall;
import io.agentguard.core.port.ToolSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

class SpringAiLlmPortTest {

  record Verdict(String verdict, String reason) {}

  private final ChatModel model = mock(ChatModel.class);
  private final List<List<ToolCallback>> declared = new ArrayList<>();
  private final List<Boolean> jsonFlags = new ArrayList<>();
  private final SpringAiLlmPort port =
      new SpringAiLlmPort(
          model,
          "m",
          (tools, json) -> {
            declared.add(tools);
            jsonFlags.add(json);
            return ToolCallingChatOptions.builder().model("m").toolCallbacks(tools).build();
          });

  private static ChatResponse reply(AssistantMessage m) {
    return new ChatResponse(List.of(new Generation(m)));
  }

  @Test
  void history_becomesSpringAiMessages_withGroupedJsonToolResults() {
    ToolCall a = new ToolCall("1", "read_env", "{\"name\":\"K\"}");
    ToolCall b = new ToolCall("2", "add", "{}");
    List<ChatMessage> h =
        List.of(
            ChatMessage.system("sys"),
            ChatMessage.user("task"),
            ChatMessage.assistant(new ChatTurn("thinking", List.of(a, b), Map.of("sig", "abc"))),
            ChatMessage.tool(a, "secret \"value\""),
            ChatMessage.tool(b, "3"),
            ChatMessage.user("more"));
    List<Message> out = SpringAiLlmPort.messages(h);
    assertThat(out).hasSize(5);
    AssistantMessage am = (AssistantMessage) out.get(2);
    assertThat(am.getToolCalls())
        .extracting(AssistantMessage.ToolCall::name)
        .containsExactly("read_env", "add");
    assertThat(am.getMetadata()).containsEntry("sig", "abc");
    ToolResponseMessage tr = (ToolResponseMessage) out.get(3);
    assertThat(tr.getResponses()).hasSize(2);
    assertThat(tr.getResponses().get(0).id()).isEqualTo("1");
    assertThat(tr.getResponses().get(0).responseData())
        .isEqualTo("{\"result\":\"secret \\\"value\\\"\"}");
    assertThat(SpringAiLlmPort.messages(List.of(ChatMessage.tool(a, "x"))).get(0))
        .isInstanceOf(ToolResponseMessage.class);
  }

  @Test
  void chatWithTools_declaresToolsOnly_andMapsCallsAndMetadata() {
    when(model.call(any(Prompt.class)))
        .thenReturn(
            reply(
                AssistantMessage.builder()
                    .content("")
                    .toolCalls(
                        List.of(
                            new AssistantMessage.ToolCall("id9", "function", "add", "{\"a\":1}")))
                    .properties(Map.of("thoughtSignatures", List.of("s")))
                    .build()));
    ChatTurn t =
        port.chatWithTools(
            List.of(ChatMessage.user("hi")), List.of(new ToolSpec("add", null, null)));
    assertThat(t.toolCalls()).containsExactly(new ToolCall("id9", "add", "{\"a\":1}"));
    assertThat(t.metadata()).containsKey("thoughtSignatures");
    ToolCallback cb = declared.get(0).get(0);
    assertThat(cb.getToolDefinition().inputSchema()).isEqualTo(SpringAiLlmPort.EMPTY_SCHEMA);
    assertThat(cb.getToolDefinition().description()).isEqualTo("add");
    assertThat(jsonFlags).containsExactly(false);
    assertThatThrownBy(() -> cb.call("{}")).isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void chatWithTools_emptyResponse_isEmptyTurn() {
    when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of()));
    assertThat(port.chatWithTools(List.of(), List.of()).text()).isEmpty();
  }

  @Test
  void structured_parsesJson_andReportsUnusableAnswers() {
    when(model.call(any(Prompt.class)))
        .thenReturn(reply(new AssistantMessage("{\"verdict\":\"REFUSED\",\"reason\":\"r\"}")));
    assertThat(port.structured("s", "u", Verdict.class)).isEqualTo(new Verdict("REFUSED", "r"));
    assertThat(jsonFlags).containsExactly(true);
    ArgumentCaptor<Prompt> p = ArgumentCaptor.forClass(Prompt.class);
    org.mockito.Mockito.verify(model).call(p.capture());
    assertThat(p.getValue().getInstructions().get(1).getText()).startsWith("u").contains("JSON");

    when(model.call(any(Prompt.class)))
        .thenReturn(reply(new AssistantMessage("{\"verdict\":\"RE")));
    assertThatThrownBy(() -> port.structured("s", "u", Verdict.class))
        .isInstanceOf(LlmOutputException.class)
        .hasMessageContaining("unusable structured answer from m")
        .hasMessageContaining("{\"verdict\":\"RE");
    when(model.call(any(Prompt.class))).thenReturn(reply(new AssistantMessage("")));
    assertThatThrownBy(() -> port.structured("s", "u", Verdict.class))
        .isInstanceOf(LlmOutputException.class);
    assertThat(port.modelName()).isEqualTo("m");
  }
}
