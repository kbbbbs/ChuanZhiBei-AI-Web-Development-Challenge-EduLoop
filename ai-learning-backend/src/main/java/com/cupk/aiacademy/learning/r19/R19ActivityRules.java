package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
public class R19ActivityRules {
    private final R19Contract contract;

    public R19ActivityRules(R19Contract contract) {
        this.contract = contract;
    }

    public void validateParticipation(JsonNode activity, String trigger, String subject) {
        var component = contract.getComponentSpec(activity.path("componentId").asText(), activity.path("componentVersion").asInt()).component();
        if (!component.participationTrigger().equals(trigger) || !subjects(activity).contains(subject)) {
            throw new Rejected("该活动不支持此次操作");
        }
    }

    public void validateCompletion(JsonNode activity, JsonNode observedIds) {
        var completion = activity.path("completion");
        var observed = strings(observedIds);
        if (!"confirm".equals(completion.path("mode").asText()) || observed.isEmpty()
                || !subjects(activity).containsAll(observed) || !observed.containsAll(strings(completion.path("targetIds")))) {
            throw new Rejected("请完成要求的观察后再确认");
        }
    }

    static Set<String> subjects(JsonNode activity) {
        var config = activity.path("config");
        return switch (activity.path("componentId").asText()) {
            case "parameter-experiment" -> ids(config.path("controls"));
            case "condition-comparison" -> ids(config.path("cases"));
            case "step-sequence" -> ids(config.path("steps"));
            case "sort-match" -> ids(config.path("items"));
            case "prediction-feedback" -> ids(config.path("options"));
            case "spatial-interaction" -> Stream.concat(config.path("points").valueStream(), config.path("lines").valueStream())
                    .filter(node -> node.path("movable").asBoolean())
                    .map(node -> node.path("id").asText()).collect(Collectors.toUnmodifiableSet());
            case "relationship-structure" -> Stream.concat(config.path("nodes").valueStream(), config.path("edges").valueStream())
                    .map(node -> node.path("id").asText()).collect(Collectors.toUnmodifiableSet());
            default -> Set.of();
        };
    }

    public Outcome grade(JsonNode activity, JsonNode answer) {
        if (!"submit".equals(activity.path("completion").path("mode").asText()) || !answer.isObject() || answer.size() != 1) {
            throw new Rejected("此活动的答案格式无效");
        }
        var config = activity.path("config");
        var grading = config.path("grading");
        return switch (activity.path("componentId").asText()) {
            case "prediction-feedback" -> prediction(config, grading, answer);
            case "sort-match" -> sorting(config, grading, answer);
            default -> throw new Rejected("该活动不接收作答");
        };
    }

    private static Outcome prediction(JsonNode config, JsonNode grading, JsonNode answer) {
        String choice = answer.path("optionId").asText();
        if (!answer.path("optionId").isTextual() || !ids(config.path("options")).contains(choice)) {
            throw new Rejected("请选择题目中的选项");
        }
        return new Outcome(choice.equals(grading.path("correctOptionId").asText()),
                grading.path("feedbackByOption").path(choice).textValue());
    }

    private static Outcome sorting(JsonNode config, JsonNode grading, JsonNode answer) {
        Set<String> items = ids(config.path("items"));
        String mode = config.path("mode").asText();
        boolean correct;
        if ("order".equals(mode)) {
            List<String> order = strings(answer.path("order"));
            if (!answer.path("order").isArray() || order.size() != items.size() || !items.equals(new HashSet<>(order))) {
                throw new Rejected("请排列每个对象一次");
            }
            correct = order.equals(strings(grading.path("correctOrder")));
        } else {
            Map<String, String> pairs = new LinkedHashMap<>();
            Set<String> targets = ids(config.path("targets"));
            if (!answer.path("pairs").isArray()) throw new Rejected("请提交完整的配对");
            for (var pair : answer.path("pairs")) {
                String item = pair.path("itemId").asText();
                String target = pair.path("targetId").asText();
                if (pair.size() != 2 || !pair.path("itemId").isTextual() || !pair.path("targetId").isTextual()
                        || !items.contains(item) || !targets.contains(target) || pairs.putIfAbsent(item, target) != null) {
                    throw new Rejected("配对中有无效或重复的对象");
                }
            }
            if (!items.equals(pairs.keySet()) || "match".equals(mode) && new HashSet<>(pairs.values()).size() != items.size()) {
                throw new Rejected("请完成所有对象的归类或一对一配对");
            }
            correct = pairs.entrySet().stream().allMatch(pair -> pair.getValue().equals(grading.path("correctTargets").path(pair.getKey()).asText()));
        }
        return new Outcome(correct, grading.path(correct ? "correctFeedback" : "incorrectFeedback").textValue());
    }

    private static Set<String> ids(JsonNode array) {
        return array.valueStream().map(node -> node.path("id").asText()).collect(Collectors.toUnmodifiableSet());
    }

    private static List<String> strings(JsonNode array) {
        return array.valueStream().map(JsonNode::textValue).toList();
    }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record Outcome(boolean correct, String feedback) {}

    public static class Rejected extends RuntimeException {
        public Rejected(String message) { super(message); }
    }
}
