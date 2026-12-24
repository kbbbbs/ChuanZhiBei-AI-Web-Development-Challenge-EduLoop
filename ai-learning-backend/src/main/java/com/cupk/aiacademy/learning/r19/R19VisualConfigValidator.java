package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class R19VisualConfigValidator {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9_-]{0,63}");
    private static final int MAX_CONFIG_BYTES = 100_000;
    private static final int MAX_CONTROLS = 8;
    private static final int MAX_POINTS = 200;
    private static final int MAX_LINES = 30;
    private static final int MAX_OBSERVATIONS = 8;
    private static final int MAX_GRAPH_NODES = 30;
    private static final int MAX_GRAPH_EDGES = 60;

    private R19VisualConfigValidator() {
    }

    static void validateSpatial(JsonNode config) {
        fields(config, "viewport", "points", "lines", "observations");
        dataBudget(config);
        JsonNode viewport = config.path("viewport");
        fields(viewport, "xMin", "xMax", "yMin", "yMax", "step");
        double xMin = number(viewport, "xMin");
        double xMax = number(viewport, "xMax");
        double yMin = number(viewport, "yMin");
        double yMax = number(viewport, "yMax");
        require(xMin < xMax && yMin < yMax && number(viewport, "step") > 0
                && Double.isFinite(xMax - xMin) && Double.isFinite(yMax - yMin), "视口范围或步长无效");

        Set<String> points = new HashSet<>();
        int controls = 0;
        for (JsonNode point : array(config, "points", 1, MAX_POINTS)) {
            fields(point, "id", "label", "x", "y", "movable");
            require(points.add(identifier(point, "id")), "点编号重复");
            text(point, "label", 120);
            double x = number(point, "x");
            double y = number(point, "y");
            require(x >= xMin && x <= xMax && y >= yMin && y <= yMax, "点坐标超出视口范围");
            if (movable(point)) controls += 2;
        }

        Set<String> lines = new HashSet<>();
        if (config.has("lines")) {
            for (JsonNode line : array(config, "lines", 0, MAX_LINES)) {
                fields(line, "id", "label", "a", "b", "c", "movable", "offsetRange");
                String id = identifier(line, "id");
                require(!points.contains(id) && lines.add(id), "点或直线编号重复");
                text(line, "label", 120);
                double normal = Math.hypot(number(line, "a"), number(line, "b"));
                double offset = number(line, "c");
                require(normal > 0 && Double.isFinite(normal) && Double.isFinite(offset / normal), "直线系数无法确定有效边界");
                boolean movable = movable(line);
                require(movable == line.has("offsetRange"), "只有可动直线必须定义偏移范围");
                if (movable) {
                    validateOffset(line.get("offsetRange"), offset, normal);
                    controls++;
                }
            }
        }
        require(controls <= MAX_CONTROLS, "空间交互的可调变量超出上限");

        for (JsonNode observation : array(config, "observations", 1, MAX_OBSERVATIONS)) {
            switch (text(observation, "type", 16)) {
                case "side" -> {
                    fields(observation, "type", "pointId", "lineId", "negativeLabel", "onLabel", "positiveLabel");
                    require(points.contains(identifier(observation, "pointId"))
                            && lines.contains(identifier(observation, "lineId")), "侧别观察引用未知的点或直线");
                    text(observation, "negativeLabel", 120);
                    text(observation, "onLabel", 120);
                    text(observation, "positiveLabel", 120);
                }
                case "distance" -> {
                    fields(observation, "type", "fromPointId", "toPointId", "label");
                    require(points.contains(identifier(observation, "fromPointId"))
                            && points.contains(identifier(observation, "toPointId")), "距离观察引用未知的点");
                    text(observation, "label", 120);
                }
                default -> throw new IllegalArgumentException("空间交互观察类型无效");
            }
        }
    }

    private static void validateOffset(JsonNode range, double offset, double normal) {
        fields(range, "min", "max", "step");
        double min = number(range, "min");
        double max = number(range, "max");
        double step = number(range, "step");
        require(min < max && step > 0 && offset >= min && offset <= max
                && Double.isFinite(min / normal) && Double.isFinite(max / normal), "直线偏移范围无效");
        double delta = Math.rint((offset - min) / step) * step;
        double rounding = 4 * Math.max(Math.ulp(offset), Math.max(Math.ulp(min), Math.ulp(delta)));
        require(Double.isFinite(delta) && Math.abs(min + delta - offset) <= Math.min(step / 8, rounding),
                "直线偏移初值不在步长网格上");
    }

    static void validateRelationship(JsonNode config) {
        fields(config, "layout", "nodes", "edges", "initialExpanded");
        dataBudget(config);
        String layout = text(config, "layout", 8);
        boolean tree = "tree".equals(layout);
        require(tree || "graph".equals(layout), "关系结构布局无效");
        require(tree || !config.has("initialExpanded"), "只有树可配置初始展开节点");

        Set<String> nodes = new HashSet<>();
        for (JsonNode node : array(config, "nodes", 1, MAX_GRAPH_NODES)) {
            fields(node, "id", "label", "description");
            require(nodes.add(identifier(node, "id")), "节点编号重复");
            text(node, "label", 120);
            if (node.has("description")) text(node, "description", 500);
        }
        Set<String> edges = new HashSet<>();
        Map<String, List<String>> children = new HashMap<>();
        Set<String> hasParent = new HashSet<>();
        for (JsonNode edge : array(config, "edges", 0, MAX_GRAPH_EDGES)) {
            fields(edge, "id", "source", "target", "label");
            String id = identifier(edge, "id");
            require(!nodes.contains(id) && edges.add(id), "节点或边编号重复");
            text(edge, "label", 120);
            String source = identifier(edge, "source");
            String target = identifier(edge, "target");
            require(nodes.contains(source) && nodes.contains(target), "关系边引用未知节点");
            if (tree) {
                require(hasParent.add(target), "树节点只能有一个父节点");
                children.computeIfAbsent(source, ignored -> new ArrayList<>()).add(target);
            }
        }
        if (config.has("initialExpanded")) {
            Set<String> expanded = new HashSet<>();
            for (JsonNode node : array(config, "initialExpanded", 0, MAX_GRAPH_NODES)) {
                String id = node.textValue();
                require(nodes.contains(id) && expanded.add(id), "初始展开列表包含未知或重复的节点");
            }
        }
        if (tree) validateTree(nodes, children, hasParent);
    }

    private static void validateTree(Set<String> nodes, Map<String, List<String>> children, Set<String> hasParent) {
        List<String> roots = nodes.stream().filter(id -> !hasParent.contains(id)).toList();
        require(roots.size() == 1, "关系树必须有且仅有一个根节点");
        Set<String> visited = new HashSet<>();
        var pending = new ArrayDeque<String>(roots);
        while (!pending.isEmpty()) {
            String node = pending.removeFirst();
            require(visited.add(node), "关系树包含环");
            pending.addAll(children.getOrDefault(node, List.of()));
        }
        require(visited.size() == nodes.size(), "关系树存在环或未连接的节点");
    }

    private static void fields(JsonNode object, String... allowed) {
        require(object.isObject(), "预览配置必须为 JSON 对象");
        Set<String> names = Set.of(allowed);
        require(object.properties().stream().allMatch(entry -> names.contains(entry.getKey())), "预览配置包含未支持的字段");
    }

    private static JsonNode array(JsonNode parent, String field, int min, int max) {
        JsonNode array = parent.path(field);
        require(array.isArray() && array.size() >= min && array.size() <= max, "列表格式或数量无效：" + field);
        return array;
    }

    private static String identifier(JsonNode object, String field) {
        String id = text(object, field, 64);
        require(IDENTIFIER.matcher(id).matches(), "对象编号格式无效：" + field);
        return id;
    }

    private static String text(JsonNode node, String field, int max) {
        String value = node.path(field).textValue();
        require(value != null && !value.isBlank() && value.codePointCount(0, value.length()) <= max, "文本格式或长度无效：" + field);
        return value;
    }

    private static double number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        require(value.isNumber() && Double.isFinite(value.doubleValue()), "数值必须为有限数：" + field);
        return value.doubleValue();
    }

    private static boolean movable(JsonNode node) {
        JsonNode value = node.path("movable");
        require(value.isBoolean(), "对象的可动状态必须为布尔值");
        return value.booleanValue();
    }

    private static void dataBudget(JsonNode config) {
        require(config.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_CONFIG_BYTES, "预览配置超过容量上限");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
