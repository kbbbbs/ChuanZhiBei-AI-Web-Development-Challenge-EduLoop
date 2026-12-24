package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class R19ParameterEvaluatorTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void recomputesPublishedGradientExampleFromDefaultsAndOverrides() throws IOException {
        try (InputStream input = getClass().getResourceAsStream(
                "/learning-content/r19/examples/parameter-experiment.json")) {
            assertNotNull(input);
            JsonNode config = mapper.readTree(input).path("blocks").path(1).path("config");
            List<R19ParameterEvaluator.Output> initial = R19ParameterEvaluator.evaluate(config, Map.of());
            assertEquals("参数轨迹 x", initial.getFirst().label());
            assertEquals("series", initial.getFirst().view());
            assertEquals(List.of(-4d, 2d, -1d), initial.getFirst().values());
            assertEquals(List.of(16d, 4d, 1d), initial.get(1).values());
            assertEquals(List.of(1d), initial.get(2).values());
            assertEquals(List.of(-2d, 1d, -0.5d),
                    R19ParameterEvaluator.evaluate(config, Map.of("x0", -2d)).getFirst().values());
        }
    }

    @Test
    void computesUniformMotionWithBothSamplingEndpointsAndFinalValue() throws IOException {
        try (InputStream input = getClass().getResourceAsStream(
                "/learning-content/r19/parameter-uniform-motion.json")) {
            assertNotNull(input);
            JsonNode config = mapper.readTree(input);
            var initial = R19ParameterEvaluator.evaluate(config, Map.of());
            var slower = R19ParameterEvaluator.evaluate(config, Map.of("speed", 3d));
            assertEquals(List.of(0d, 6d, 12d, 18d), initial.get(0).values());
            assertEquals(List.of(18d), initial.get(1).values());
            assertEquals(List.of(0d, 3d, 6d, 9d), slower.get(0).values());
            assertEquals(List.of(9d), slower.get(1).values());
        }
    }

    @Test
    void validatesGridOverridesAndRejectsNameCollisions() {
        ObjectNode config = config();
        assertEquals(List.of(0.3), R19ParameterEvaluator.evaluate(config, Map.of("x", 0.3)).getFirst().values());
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of("x", 0.31)));
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of("x", 1.1)));
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of("x", Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of("y", 0.3)));
        config.putArray("constants").addObject().put("id", "x").put("value", 1);
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));
    }

    @Test
    void rejectsUnsupportedOperationsInvalidVariablesAndNonFiniteResults() {
        ObjectNode config = config();
        ObjectNode output = (ObjectNode) config.path("outputs").get(0);
        for (ObjectNode invalid : List.of(
                mapper.createObjectNode().put("op", "unsupported"),
                variable("outside"),
                operation("div", literal(1d), literal(0d)),
                operation("sqrt", literal(-1d)),
                operation("pow", literal(10d), literal(13d)))) {
            output.set("expression", invalid);
            assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));
        }
    }

    @Test
    void checksExpressionDepthAndNodeCountIndependently() {
        ObjectNode config = config();
        ObjectNode output = (ObjectNode) config.path("outputs").get(0);
        ObjectNode deep = literal(1d);
        for (int i = 0; i < 16; i++) {
            deep = operation("abs", deep);
        }
        output.set("expression", deep);
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));

        ObjectNode broad = literal(0d);
        for (int i = 0; i < 7; i++) {
            broad = operation("add", broad.deepCopy(), broad.deepCopy());
        }
        output.set("expression", broad);
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));
    }

    @Test
    void countsPlottedPointsAcrossAllSeriesIncludingIterationStart() {
        ObjectNode config = config();
        ObjectNode iteration = config.putObject("iteration").put("stateId", "n").put("steps", 99);
        iteration.set("initial", literal(0d));
        iteration.set("update", operation("add", variable("n"), literal(1d)));
        ArrayNode outputs = config.putArray("outputs");
        output(outputs, "第一次序列", "series", variable("n"));
        output(outputs, "第二次序列", "series", variable("n"));
        assertEquals(100, R19ParameterEvaluator.evaluate(config, Map.of()).getFirst().values().size());
        iteration.put("steps", 100);
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));
    }

    @Test
    void rejectsStateReferencesInInitialExpressionAndMixedModes() {
        ObjectNode config = config();
        ObjectNode iteration = config.putObject("iteration").put("stateId", "n").put("steps", 1);
        iteration.set("initial", variable("n"));
        iteration.set("update", variable("n"));
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));
        iteration.set("initial", literal(5d));
        assertEquals(List.of(0.2), R19ParameterEvaluator.evaluate(config, Map.of()).getFirst().values());
        config.putObject("sampling").put("sampleId", "t").put("from", 1).put("to", 2).put("points", 2);
        assertThrows(IllegalArgumentException.class, () -> R19ParameterEvaluator.evaluate(config, Map.of()));
    }

    private ObjectNode config() {
        ObjectNode config = mapper.createObjectNode();
        config.putArray("controls").addObject().put("id", "x").put("label", "变量")
                .put("min", 0.1).put("max", 1.0).put("step", 0.1).put("initial", 0.2);
        output(config.putArray("outputs"), "变量值", "value", variable("x"));
        return config;
    }

    private void output(ArrayNode outputs, String label, String view, JsonNode expression) {
        outputs.addObject().put("label", label).put("view", view).set("expression", expression);
    }

    private ObjectNode operation(String name, JsonNode... operands) {
        ObjectNode operation = mapper.createObjectNode().put("op", name);
        ArrayNode arguments = operation.putArray("args");
        for (JsonNode operand : operands) arguments.add(operand);
        return operation;
    }

    private ObjectNode literal(double value) {
        return mapper.createObjectNode().put("op", "literal").put("value", value);
    }

    private ObjectNode variable(String name) {
        return mapper.createObjectNode().put("op", "var").put("name", name);
    }
}
