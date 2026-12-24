package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.regex.Pattern;

/** Validates the parameter experiment configuration and computes its declared outputs. */
public final class R19ParameterEvaluator {
    private static final int MAX_CONTROLS = 8;
    private static final int MAX_CONSTANTS = 32;
    private static final int MAX_OUTPUTS = 8;
    private static final int MAX_STEPS = 100;
    private static final int MAX_POINTS = 200;
    private static final int MAX_CONFIG_BYTES = 100_000;
    private static final int MAX_DEPTH = 16;
    private static final int MAX_NODES = 128;
    private static final double MAX_MAGNITUDE = 1e12;
    private static final long MAX_RUNTIME = TimeUnit.SECONDS.toNanos(1);
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9_-]{0,63}");
    private static final Map<String, DoubleUnaryOperator> UNARY = Map.of(
            "neg", x -> -x, "abs", Math::abs, "sqrt", Math::sqrt);
    private static final Map<String, DoubleBinaryOperator> BINARY = Map.of(
            "add", (a, b) -> a + b, "sub", (a, b) -> a - b, "mul", (a, b) -> a * b,
            "div", (a, b) -> a / b, "pow", Math::pow, "min", Math::min, "max", Math::max);

    private R19ParameterEvaluator() {
    }

    public record Output(String label, String view, List<Double> values) {
        public Output {
            values = List.copyOf(values);
        }
    }

    public static final class EvaluationException extends IllegalArgumentException {
        private final String code;
        private final String path;

        private EvaluationException(String code, String path, String message) {
            super(message);
            this.code = code;
            this.path = path;
        }

        public String code() {
            return code;
        }

        public String path() {
            return path;
        }
    }

    public static List<Output> evaluate(JsonNode config, Map<String, Double> overrides) {
        long started = System.nanoTime();
        checkTime(started);
        requireFields(config, "", "controls", "constants", "iteration", "sampling", "outputs");
        if (overrides == null || overrides.size() > MAX_CONTROLS) {
            throw error("INVALID_BINDING", "/overrides", "参数必须为已声明的控件值");
        }
        Map<String, Double> bindings = readBindings(config, overrides);
        Sweep sweep = readSweep(config, bindings);
        List<OutputSpec> outputs = readOutputs(config.get("outputs"), bindings.keySet(), sweep);
        if (config.toString().getBytes(StandardCharsets.UTF_8).length > MAX_CONFIG_BYTES) {
            throw error("DATA_LIMIT", "", "参数实验配置超过 100000 字节");
        }

        List<Double> samples = sweep.values(bindings, started);
        List<Output> results = new ArrayList<>(outputs.size());
        for (OutputSpec output : outputs) {
            checkTime(started);
            List<Double> values = new ArrayList<>();
            if ("series".equals(output.view())) {
                for (double sample : samples) {
                    checkTime(started);
                    bindings.put(sweep.id(), sample);
                    values.add(output.expression().evaluate(bindings));
                }
            } else {
                if (!samples.isEmpty()) {
                    bindings.put(sweep.id(), samples.getLast());
                }
                values.add(output.expression().evaluate(bindings));
            }
            results.add(new Output(output.label(), output.view(), values));
        }
        checkTime(started);
        return List.copyOf(results);
    }

    private static Map<String, Double> readBindings(JsonNode config, Map<String, Double> overrides) {
        Map<String, Double> bindings = new HashMap<>();
        Set<String> controls = new HashSet<>();
        JsonNode controlArray = requireArray(config.get("controls"), "/controls", 1, MAX_CONTROLS);
        for (int i = 0; i < controlArray.size(); i++) {
            String path = "/controls/" + i;
            JsonNode control = controlArray.get(i);
            requireFields(control, path, "id", "label", "min", "max", "step", "initial");
            String id = identifier(control.get("id"), path + "/id");
            unique(bindings, id, path + "/id");
            label(control.get("label"), path + "/label");
            double min = number(control.get("min"), path + "/min");
            double max = number(control.get("max"), path + "/max");
            double step = number(control.get("step"), path + "/step");
            if (!(min < max && step > 0)) {
                throw error("INVALID_BINDING", path, "控件范围必须可变且步长必须为正");
            }
            double initial = number(control.get("initial"), path + "/initial");
            checkGrid(initial, min, max, step, path + "/initial");

            double selected = initial;
            if (overrides.containsKey(id)) {
                Double override = overrides.get(id);
                if (override == null || !Double.isFinite(override)) {
                    throw error("INVALID_BINDING", "/overrides/" + id, "控件值必须为有限数");
                }
                checkGrid(override, min, max, step, "/overrides/" + id);
                selected = override;
            }
            bindings.put(id, selected);
            controls.add(id);
        }
        if (!controls.containsAll(overrides.keySet())) {
            throw error("INVALID_BINDING", "/overrides", "只能覆盖已声明的控件值");
        }
        if (config.has("constants")) {
            JsonNode constants = requireArray(config.get("constants"), "/constants", 0, MAX_CONSTANTS);
            for (int i = 0; i < constants.size(); i++) {
                String path = "/constants/" + i;
                JsonNode constant = constants.get(i);
                requireFields(constant, path, "id", "value");
                String id = identifier(constant.get("id"), path + "/id");
                unique(bindings, id, path + "/id");
                bindings.put(id, number(constant.get("value"), path + "/value"));
            }
        }
        return bindings;
    }

    private static void checkGrid(double value, double min, double max, double step, String path) {
        double units = (value - min) / step;
        double offset = Math.rint(units) * step;
        double nearest = min + offset;
        double rounding = 4 * Math.max(Math.ulp(value), Math.max(Math.ulp(min), Math.ulp(offset)));
        if (value < min || value > max || !Double.isFinite(nearest)
                || Math.abs(nearest - value) > Math.min(step / 8, rounding)) {
            throw error("INVALID_BINDING", path, "控件值超出范围或不在步长网格上");
        }
    }

    private static Sweep readSweep(JsonNode config, Map<String, Double> bindings) {
        if (config.has("iteration") && config.has("sampling")) {
            throw error("INVALID_BINDING", "", "迭代和采样不能同时启用");
        }
        if (config.has("iteration")) {
            JsonNode iteration = config.get("iteration");
            requireFields(iteration, "/iteration", "stateId", "initial", "update", "steps");
            String id = identifier(iteration.get("stateId"), "/iteration/stateId");
            unique(bindings, id, "/iteration/stateId");
            int size = integer(iteration.get("steps"), "/iteration/steps", 1, MAX_STEPS) + 1;
            Expression initial = compile(iteration.get("initial"), "/iteration/initial", bindings.keySet());
            bindings.put(id, 0d);
            Expression update = compile(iteration.get("update"), "/iteration/update", bindings.keySet());
            return new Iteration(id, size, initial, update);
        }
        if (config.has("sampling")) {
            JsonNode sampling = config.get("sampling");
            requireFields(sampling, "/sampling", "sampleId", "from", "to", "points");
            String id = identifier(sampling.get("sampleId"), "/sampling/sampleId");
            unique(bindings, id, "/sampling/sampleId");
            double from = number(sampling.get("from"), "/sampling/from");
            double to = number(sampling.get("to"), "/sampling/to");
            if (!(from < to)) {
                throw error("INVALID_BINDING", "/sampling", "采样起点必须小于终点");
            }
            int size = integer(sampling.get("points"), "/sampling/points", 2, MAX_POINTS);
            bindings.put(id, from);
            return new Sampling(id, size, from, to);
        }
        return new NoSweep();
    }

    private static List<OutputSpec> readOutputs(JsonNode node, Set<String> names, Sweep sweep) {
        JsonNode outputs = requireArray(node, "/outputs", 1, MAX_OUTPUTS);
        List<OutputSpec> specs = new ArrayList<>(outputs.size());
        int plottedPoints = 0;
        for (int i = 0; i < outputs.size(); i++) {
            String path = "/outputs/" + i;
            JsonNode output = outputs.get(i);
            requireFields(output, path, "label", "expression", "view");
            String view = output.path("view").asText();
            if ("series".equals(view)) {
                if (sweep.size() == 0) {
                    throw error("INVALID_BINDING", path + "/view", "系列输出需要迭代或采样");
                }
                plottedPoints += sweep.size();
                if (plottedPoints > MAX_POINTS) {
                    throw error("DATA_LIMIT", path + "/view", "所有系列的绘图点合计最多 200");
                }
            } else if (!"value".equals(view)) {
                throw error("INVALID_STRUCTURE", path + "/view", "输出类型必须为 value 或 series");
            }
            specs.add(new OutputSpec(label(output.get("label"), path + "/label"), view,
                    compile(output.get("expression"), path + "/expression", names)));
        }
        return specs;
    }

    private static Expression compile(JsonNode node, String path, Set<String> names) {
        return new Compiler(names).expression(node, path, 1);
    }

    private static final class Compiler {
        private final Set<String> names;
        private int nodes;

        private Compiler(Set<String> names) {
            this.names = names;
        }

        private Expression expression(JsonNode node, String path, int depth) {
            if (++nodes > MAX_NODES || depth > MAX_DEPTH) {
                throw error("DATA_LIMIT", path, "表达式最多 128 个节点及 16 层");
            }
            if (node == null || !node.isObject()) {
                throw error("INVALID_FORMULA", path, "表达式必须为受限运算对象");
            }
            String op = node.path("op").asText();
            if ("literal".equals(op)) {
                requireFields(node, path, "op", "value");
                double value = number(node.get("value"), path + "/value");
                return bindings -> value;
            }
            if ("var".equals(op)) {
                requireFields(node, path, "op", "name");
                String name = identifier(node.get("name"), path + "/name");
                if (!names.contains(name)) {
                    throw error("INVALID_BINDING", path + "/name", "表达式引用了未声明的变量");
                }
                return bindings -> bindings.get(name);
            }
            DoubleUnaryOperator unary = UNARY.get(op);
            DoubleBinaryOperator binary = BINARY.get(op);
            if (unary == null && binary == null) {
                throw error("INVALID_FORMULA", path + "/op", "表达式包含未支持的运算");
            }
            requireFields(node, path, "op", "args");
            JsonNode operands = node.get("args");
            int arity = unary == null ? 2 : 1;
            if (operands == null || !operands.isArray() || operands.size() != arity) {
                throw error("INVALID_FORMULA", path + "/args", "运算参数数量不匹配");
            }
            Expression left = expression(operands.get(0), path + "/args/0", depth + 1);
            if (unary != null) {
                return bindings -> checkedResult(unary.applyAsDouble(left.evaluate(bindings)), path);
            }
            Expression right = expression(operands.get(1), path + "/args/1", depth + 1);
            return bindings -> checkedResult(binary.applyAsDouble(left.evaluate(bindings), right.evaluate(bindings)), path);
        }
    }

    @FunctionalInterface
    private interface Expression {
        double evaluate(Map<String, Double> bindings);
    }

    private record OutputSpec(String label, String view, Expression expression) {
    }

    private interface Sweep {
        String id();
        int size();
        List<Double> values(Map<String, Double> bindings, long started);
    }

    private record NoSweep() implements Sweep {
        @Override
        public String id() {
            return "";
        }

        @Override
        public int size() {
            return 0;
        }

        @Override
        public List<Double> values(Map<String, Double> bindings, long started) {
            return List.of();
        }
    }

    private record Sampling(String id, int size, double from, double to) implements Sweep {
        @Override
        public List<Double> values(Map<String, Double> bindings, long started) {
            List<Double> result = new ArrayList<>(size);
            result.add(from);
            for (int i = 1; i < size - 1; i++) {
                checkTime(started);
                result.add(from + (to - from) * (i / (double) (size - 1)));
            }
            result.add(to);
            return result;
        }
    }

    private record Iteration(String id, int size, Expression initial, Expression update) implements Sweep {
        @Override
        public List<Double> values(Map<String, Double> bindings, long started) {
            List<Double> result = new ArrayList<>(size);
            double state = initial.evaluate(bindings);
            result.add(state);
            for (int i = 1; i < size; i++) {
                checkTime(started);
                bindings.put(id, state);
                state = update.evaluate(bindings);
                result.add(state);
            }
            return result;
        }
    }

    private static void requireFields(JsonNode node, String path, String... allowed) {
        if (node == null || !node.isObject()) {
            throw error("INVALID_STRUCTURE", path, "必须提供配置对象");
        }
        Set<String> known = Set.of(allowed);
        for (var names = node.fieldNames(); names.hasNext();) {
            if (!known.contains(names.next())) {
                throw error("INVALID_STRUCTURE", path, "含有未允许的字段");
            }
        }
    }

    private static JsonNode requireArray(JsonNode node, String path, int min, int max) {
        if (node == null || !node.isArray() || node.size() < min) {
            throw error("INVALID_STRUCTURE", path, "配置数组缺失或条数不足");
        }
        if (node.size() > max) {
            throw error("DATA_LIMIT", path, "配置条数超过允许上限");
        }
        return node;
    }

    private static String identifier(JsonNode node, String path) {
        if (node == null || !node.isTextual() || !IDENTIFIER.matcher(node.textValue()).matches()) {
            throw error("INVALID_BINDING", path, "必须提供合法变量标识");
        }
        return node.textValue();
    }

    private static void unique(Map<String, Double> names, String name, String path) {
        if (names.containsKey(name)) {
            throw error("INVALID_BINDING", path, "变量标识不得重复");
        }
    }

    private static String label(JsonNode node, String path) {
        if (node == null || !node.isTextual() || node.textValue().isEmpty()
                || node.textValue().codePointCount(0, node.textValue().length()) > 120) {
            throw error("INVALID_STRUCTURE", path, "必须提供最多 120 字的显示标签");
        }
        return node.textValue();
    }

    private static int integer(JsonNode node, String path, int min, int max) {
        double value = number(node, path);
        if (value != Math.rint(value) || value < min) {
            throw error("INVALID_STRUCTURE", path, "须提供范围内的整数");
        }
        if (value > max) {
            throw error("DATA_LIMIT", path, "计算次数超过允许上限");
        }
        return (int) value;
    }

    private static double number(JsonNode node, String path) {
        if (node == null || !node.isNumber() || !Double.isFinite(node.doubleValue())) {
            throw error("INVALID_STRUCTURE", path, "必须提供有限数值");
        }
        if (Math.abs(node.doubleValue()) > MAX_MAGNITUDE) {
            throw error("DATA_LIMIT", path, "数值绝对值最多为 10¹²");
        }
        return node.doubleValue();
    }

    private static double checkedResult(double value, String path) {
        if (!Double.isFinite(value) || Math.abs(value) > MAX_MAGNITUDE) {
            throw error("INVALID_FORMULA", path, "计算结果非有限或超过数值范围");
        }
        return value;
    }

    private static void checkTime(long started) {
        if (Thread.currentThread().isInterrupted() || System.nanoTime() - started >= MAX_RUNTIME) {
            throw error("RUNTIME_LIMIT", "", "计算已中止或达到单次 1 秒预算");
        }
    }

    private static EvaluationException error(String code, String path, String message) {
        return new EvaluationException(code, path, message);
    }
}
