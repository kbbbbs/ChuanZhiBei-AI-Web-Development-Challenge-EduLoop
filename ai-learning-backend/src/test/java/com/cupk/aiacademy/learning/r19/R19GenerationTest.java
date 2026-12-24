package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.agent.core.llm.ChatModelClient;
import com.cupk.aiacademy.agent.core.llm.ChatModelTimeoutException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class R19GenerationTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final R19Contract contract = new R19Contract(mapper);
    private final ChatModelClient model = mock(ChatModelClient.class);
    private final R19Generation generator = new R19Generation(model, contract, mapper);

    @Test
    void activityPromptEndsWithACompleteRegisteredResponseAndPreservesRetryFeedback() throws Exception {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[{"title":"判断","markdown":"先预测","activities":[
                  {"title":"变号","objective":"观察损失","reason":"比较两次更新","componentId":"prediction-feedback"}]}]}
                """));
        var example = contract.getComponentSpec("prediction-feedback", 1).exampleConfig();
        var answer = mapper.createObjectNode().put("instructions", "选择").put("fallback", "说出你的理由");
        answer.set("config", example);
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(
                response("{\"instructions\":\"选择\",\"fallback\":\"想一想\",\"config\":{}}"), response(answer.toString()));
        assertFalse(generator.fill(input(), generator.plan(input()), null, ignored -> {}).hasPendingWork());
        var requests = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(model,times(2)).call(requests.capture(),any(Duration.class));
        var retry = requests.getValue().getInstructions().getLast().getText();
        assertTrue(retry.contains("INVALID_STRUCTURE"));
        String prefix = "返回格式示例：";
        assertTrue(retry.contains(prefix));
        var sample = mapper.readTree(retry.substring(retry.lastIndexOf(prefix)+prefix.length()));
        assertEquals(3, sample.size());
        assertEquals(example, sample.path("config"));
        assertTrue(sample.hasNonNull("instructions") && sample.hasNonNull("fallback"));
    }

    @Test
    void zeroActivitiesIsValidAndMakesNoGenerationCall() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[{"title":"定义","markdown":"梯度说明。"},{"title":"小结","markdown":"阅读内容。","activities":null}]}
                """));
        var draft = generator.plan(input());
        assertFalse(draft.hasPendingWork());
        assertEquals("梯度说明。\n\n阅读内容。", draft.markdown());
        verify(model, never()).call(any(Prompt.class), any(Duration.class));
    }

    @Test
    void invalidPlanStructureGetsOneCorrectionWithOnlySafeFeedback() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[{"title":"定义","markdown":"先讲解"},
                             {"title":"判断","markdown":"有问题","untrustedField":"DO_NOT_ECHO"}]}
                """), response("""
                {"sections":[{"title":"定义","markdown":"先讲解"},
                             {"title":"判断","markdown":"再判断"}]}
                """));
        assertEquals("先讲解\n\n再判断", generator.plan(input()).markdown());
        var requests = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).callPlanning(requests.capture(), any(Duration.class));
        String retry = requests.getValue().getInstructions().getLast().getText();
        assertTrue(retry.contains("/sections/1"));
        assertTrue(retry.contains("课程目标与资料"));
        assertFalse(retry.contains("DO_NOT_ECHO"));
        assertFalse(retry.contains("untrustedField"));
        verify(model, never()).call(any(Prompt.class), any(Duration.class));
    }

    @Test
    void repeatedStructuralFailureIdentifiesTheAffectedSectionAndNeverApprovesIt() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[{"title":"定义","markdown":"先讲解"},{"title":"判断","markdown":"正文","sources":["s1"]}]}
                """));
        var failure = assertThrows(R19Contract.ContractException.class, () -> generator.plan(input()));
        var error = failure.errors().getFirst();
        assertEquals("INVALID_STRUCTURE", error.code());
        assertEquals("/sections/1/sources/0", error.path());
        assertTrue(failure.getMessage().contains("第 2 小节"));
        assertTrue(failure.getMessage().contains("来源"));
        verify(model, times(2)).callPlanning(any(), any());
        verifyNoMoreInteractions(model);
    }

    @Test
    void noReferenceExampleInCourseOnlyModeAndNoRetryForUnauthorizedReferences() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[{"title":"定义","markdown":"正文","sources":[{"key":"s1","dependency":"citation-only"}]}]}
                """));
        var failure = assertThrows(R19Contract.ContractException.class, () -> generator.plan(input()));
        assertEquals("SOURCE_UNAVAILABLE", failure.errors().getFirst().code());
        var request = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(model).callPlanning(request.capture(), any(Duration.class));
        String system = request.getValue().getInstructions().getFirst().getText();
        assertFalse(system.contains("\"s1\""));
        assertTrue(system.contains("\"sources\":[]"));
        verifyNoMoreInteractions(model);
    }

    @Test
    void acceptsStandaloneJsonFenceWithWindowsLineEndingsWithoutRetry() {
        when(model.callPlanning(any(), any())).thenReturn(response(
                "```JSON\r\n{\"sections\":[{\"title\":\"定义\",\"markdown\":\"正文\"}]}\r\n```"));
        assertEquals("正文", generator.plan(input()).markdown());
        verify(model).callPlanning(any(), any());
        verifyNoMoreInteractions(model);
    }

    @Test
    void planningTimeoutAndMalformedFallbackDoNotTriggerAThirdCall() {
        when(model.callPlanning(any(), any())).thenThrow(new ChatModelTimeoutException("planning timeout", null));
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(response("{}"));
        assertThrows(R19Contract.ContractException.class, () -> generator.plan(input()));
        verify(model).callPlanning(any(), any());
        verify(model).call(any(Prompt.class), any(Duration.class));
        verifyNoMoreInteractions(model);
    }

    @Test
    void aShortPlanningBudgetCanHandOffCompleteLessonProseToGeneration() {
        when(model.callPlanning(any(), any())).thenThrow(new ChatModelTimeoutException("planning timeout", null));
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(response("""
                {"sections":[{"title":"定义","markdown":"梯度说明。","activities":[]}]}
                """));
        assertEquals("梯度说明。", generator.plan(input()).markdown());
        verify(model).call(any(Prompt.class), eq(Duration.ofSeconds(90)));
    }

    @Test
    void explicitSectionCanOverrideReadingPolicyWhileConflictsStayReadable() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[
                  {"title":"背景","markdown":"保持图文","activities":[
                    {"title":"误加的题","componentId":"prediction-feedback","objective":"回顾","reason":"尝试"}]},
                  {"title":"比较","markdown":"观察两个方案"},
                  {"title":"待确认","markdown":"老师的两条要求冲突"}
                ]}
                """));
        var input = new R19Generation.Input("lesson-1", "比较", "测试政策", List.of(), true, false, List.of(
                new R19Generation.SectionIntent("比较", "REQUIRE", "condition-comparison"),
                new R19Generation.SectionIntent("待确认", "READ_ONLY", null),
                new R19Generation.SectionIntent("待确认", "REQUIRE", null)));
        var draft = generator.plan(input);
        assertTrue(draft.sections().get(0).activities().isEmpty());
        assertEquals("condition-comparison", draft.sections().get(1).activities().getFirst().componentId());
        assertTrue(draft.sections().get(2).activities().isEmpty());
        assertTrue(draft.sections().get(2).notice().contains("冲突"));
    }

    @Test
    void anUnavailableTeacherRequestedComponentRemainsVisibleForResolution() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[{"title":"实验","markdown":"可以继续读。"}]}
                """));
        var input = new R19Generation.Input("lesson-1", "比较", "测试政策", List.of(), false, false, List.of(
                new R19Generation.SectionIntent("实验", "REQUIRE", "unregistered-vr")));
        var draft = generator.fill(input, generator.plan(input), null, updated -> {});
        var activity = draft.sections().getFirst().activities().getFirst();
        assertEquals("FAILED", activity.status());
        assertEquals("UNSUPPORTED_COMPONENT", activity.errors().getFirst().code());
        assertEquals("可以继续读。", draft.markdown());
        verify(model, never()).call(any(Prompt.class), any(Duration.class));
    }

    @Test
    void checkpointRetainsIndependentReadingAndReplacesOnlyUnavailableDependencies() {
        var example = contract.read("examples/parameter-experiment.json").path("blocks").get(1);
        var citation = source("citation-only");
        var embedded = source("embedded-content");
        var active = source("runtime-data");
        var slot = new R19Generation.Activity("changing", "受限实验", "parameter-experiment", "比较数据", "观察",
                List.of(active), "GENERATED", (com.fasterxml.jackson.databind.node.ObjectNode) example, List.of(), 1, 0);
        var draft = new R19Generation.Draft("lesson-1", "讲解", List.of(
                new R19Generation.Section("citation", "自编讲解", "独立内容", List.of(citation), List.of(slot)),
                new R19Generation.Section("excerpt", "受限段落", "禁止保留该摘录", List.of(embedded), List.of())));

        var safe = generator.revalidateSources(draft, reference -> false);
        assertEquals("独立内容", safe.sections().getFirst().markdown());
        assertTrue(safe.sections().getFirst().origins().isEmpty());
        var failed = safe.sections().getFirst().activities().getFirst();
        assertEquals("SOURCE_UNAVAILABLE", failed.errors().getFirst().code());
        assertNull(failed.block());
        var affected = safe.sections().getLast();
        assertFalse(affected.markdown().contains("禁止保留该摘录"));
        assertTrue(safe.hasPendingWork());
        assertEquals(affected.activities().getFirst().id(),
                generator.revalidateSources(draft, reference -> false).sections().getLast().activities().getFirst().id());
    }

    private com.fasterxml.jackson.databind.JsonNode source(String dependency) {
        var ref = mapper.createObjectNode().put("type", "reference").put("documentId", "doc")
                .put("documentVersion", "1").put("dependency", dependency);
        ref.putObject("locator").put("kind", "chunk").put("chunkId", "chunk");
        return ref;
    }

    @Test
    void keepsSectionsAndOnlyRetriesTheInvalidSlot() {
        when(model.callPlanning(any(), any())).thenReturn(response("""
                {"sections":[
                  {"title":"讲解","markdown":"观察位置如何变化。","activities":[
                    {"title":"实验","componentId":"parameter-experiment","objective":"理解梯度的变化","reason":"比较两次迭代","sources":[]} ]},
                  {"title":"总结","markdown":"这是后续总结。","activities":[]}
                ]}
                """));
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(response("""
                {"instructions":"拖动滑杆","fallback":"阅读解释","config":{"unexpected":true}}
                """));
        var before = generator.plan(input());
        var slot = before.sections().getFirst().activities().getFirst();
        var saved = new ArrayList<R19Generation.Draft>();
        var failed = generator.fill(input(), before, null, saved::add);
        assertTrue(failed.hasPendingWork());
        assertEquals("FAILED", failed.sections().getFirst().activities().getFirst().status());
        assertTrue(failed.markdown().contains("这是后续总结。"));
        verify(model, times(2)).call(any(Prompt.class), any(Duration.class));
        var first = saved.getFirst().sections().getFirst().activities().getFirst();
        var second = saved.get(1).sections().getFirst().activities().getFirst();
        assertEquals(1, first.attempts());
        assertEquals(2, second.attempts());
        assertEquals(first.deadlineEpochMs(), second.deadlineEpochMs());

        var config = contract.getComponentSpec("parameter-experiment", 1).exampleConfig();
        when(model.call(any(Prompt.class), any(Duration.class))).thenReturn(response(
                mapper.createObjectNode().put("instructions", "拖动参数查看变化").put("fallback", "继续阅读总结")
                        .set("config", config).toString()));
        var repaired = generator.fill(input(), failed, slot.id(), saved::add);
        assertFalse(repaired.hasPendingWork());
        assertEquals(failed.markdown(), repaired.markdown());
        assertEquals(failed.sections().getLast(), repaired.sections().getLast());
        assertEquals(slot.id(), repaired.sections().getFirst().activities().getFirst().id());
        assertEquals("GENERATED", repaired.sections().getFirst().activities().getFirst().status());
    }

    @Test
    void interruptedActivityDoesNotStartAnotherAttemptAfterItsOriginalDeadline() {
        var draft = new R19Generation.Draft("lesson-1", "学习率", List.of(new R19Generation.Section(
                "section-1", "讲解", "依次观察变化", List.of(), List.of(new R19Generation.Activity(
                "experiment-1", "调参", "parameter-experiment", "比较轨迹", "观察参数变化",
                List.of(), "PENDING", null, List.of(), 1, System.currentTimeMillis() - 1000)))));
        var recovered = generator.fill(input(), draft, null, updated -> {});
        var slot = recovered.sections().getFirst().activities().getFirst();
        assertEquals("FAILED", slot.status());
        assertEquals("GENERATION_TIMEOUT", slot.errors().getFirst().code());
        verifyNoInteractions(model);
    }

    private static R19Generation.Input input() {
        return new R19Generation.Input("lesson-1", "学习率", "课程目标与资料", List.of(), false);
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
