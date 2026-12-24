package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class R19ContractBoundaryTest {
    private final R19Contract contract = new R19Contract(new ObjectMapper());

    @Test
    void variableAndSeriesLimitsAcceptTheirBoundaryAndRejectOneMore() {
        var block = activity("parameter-experiment");
        var config = block.withObject("/config");
        var controls = config.withArray("controls");
        for (int i = 2; i < 8; i++) addControl(config, i);
        contract.validateActivity(block);
        addControl(config, 8);
        reject(block, "/controls");
        controls.remove(8);

        config.remove("iteration");
        var sampling = config.putObject("sampling").put("sampleId", "t").put("from", 0).put("to", 5).put("points", 200);
        config.putArray("outputs").addObject().put("label", "路程").put("view", "series").putObject("expression")
                .put("op", "var").put("name", "t");
        contract.validateActivity(block);
        assertEquals(200, R19ParameterEvaluator.evaluate(config, java.util.Map.of()).getFirst().values().size());
        sampling.put("points", 201);
        reject(block, "/sampling/points");
    }

    @Test
    void stepsGraphAndGradedActivitiesRespectConfiguredCardinalities() {
        var flow = activity("step-sequence");
        var steps = flow.withObject("/config").putArray("steps");
        for (int i = 0; i < 100; i++) steps.addObject().put("id", "s" + i).put("title", "阶段").put("description", "观察此步");
        contract.validateActivity(flow);
        steps.addObject().put("id", "s100").put("title", "额外步骤").put("description", "越界");
        reject(flow, "/steps");

        var relationship = activity("relationship-structure");
        var graph = relationship.withObject("/config");
        graph.put("layout", "graph").remove("initialExpanded");
        var nodes = graph.putArray("nodes");
        for (int i = 0; i < 30; i++) nodes.addObject().put("id", "n" + i).put("label", "节点 " + i);
        var edges = graph.putArray("edges");
        for (int i = 0; i < 60; i++) edges.addObject().put("id", "e" + i).put("source", "n" + (i % 30))
                .put("target", "n" + ((i + 1 + i / 30) % 30)).put("label", "连接");
        contract.validateActivity(relationship);
        nodes.addObject().put("id", "n30").put("label", "额外节点");
        reject(relationship, "/nodes");
        nodes.remove(30);
        edges.addObject().put("id", "e60").put("source", "n1").put("target", "n10").put("label", "额外连接");
        reject(relationship, "/edges");

        var prediction = activity("prediction-feedback");
        var predictionConfig = prediction.withObject("/config");
        for (int i = 3; i < 6; i++) addOption(predictionConfig, i);
        contract.validateActivity(prediction);
        addOption(predictionConfig, 6);
        reject(prediction, "/options");

        var sorting = activity("sort-match");
        var sortingConfig = sorting.withObject("/config");
        for (int i = 3; i < 12; i++) addItem(sortingConfig, i);
        contract.validateActivity(sorting);
        addItem(sortingConfig, 12);
        reject(sorting, "/items");
    }

    @Test
    void configBudgetCountsUtf8BytesRatherThanCharacters() {
        var flow = activity("step-sequence");
        var config = flow.withObject("/config");
        var steps = config.putArray("steps");
        for (int i = 0; i < 100; i++) steps.addObject().put("id", "s" + i).put("title", "阶段").put("description", "观");
        int remaining = 100_000 - config.toString().getBytes(StandardCharsets.UTF_8).length;
        for (var entry : steps) {
            var step = (ObjectNode) entry;
            int chinese = Math.min(remaining / 3, 380);
            remaining -= chinese * 3;
            int ascii = Math.min(remaining, 3);
            remaining -= ascii;
            step.put("description", "观" + "察".repeat(chinese) + "a".repeat(ascii));
        }
        assertEquals(0, remaining);
        assertEquals(100_000, config.toString().getBytes(StandardCharsets.UTF_8).length);
        contract.validateActivity(flow);
        var last = (ObjectNode) steps.get(99);
        last.put("description", last.path("description").asText() + "a");
        var error = assertThrows(R19Contract.ContractException.class, () -> contract.validateActivity(flow));
        assertEquals("DATA_LIMIT", error.errors().getFirst().code());
        assertEquals("/config", error.errors().getFirst().path());
    }

    private ObjectNode activity(String id) {
        return (ObjectNode) contract.read("examples/" + id + ".json").path("blocks").get(1);
    }

    private static void addControl(ObjectNode config, int i) {
        config.withArray("controls").addObject().put("id", "v" + i).put("label", "变量 " + i)
                .put("min", 0).put("max", 10).put("step", 1).put("initial", 5);
    }

    private static void addOption(ObjectNode config, int i) {
        config.withArray("options").addObject().put("id", "o" + i).put("label", "选项 " + i);
        config.withObject("/grading/feedbackByOption").put("o" + i, "请检查更新式");
    }

    private static void addItem(ObjectNode config, int i) {
        config.withArray("items").addObject().put("id", "i" + i).put("label", "对象 " + i);
        config.withObject("/grading").withArray("correctOrder").add("i" + i);
    }

    private void reject(ObjectNode target, String pathPart) {
        var error = assertThrows(R19Contract.ContractException.class, () -> contract.validateActivity(target));
        assertTrue(error.errors().stream().anyMatch(item -> item.path().contains(pathPart)), error.errors().toString());
    }
}
