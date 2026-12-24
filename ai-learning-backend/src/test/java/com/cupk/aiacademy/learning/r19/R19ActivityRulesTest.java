package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class R19ActivityRulesTest {
    private final ObjectMapper json = new ObjectMapper();
    private final R19Contract contract = new R19Contract(json);
    private final R19ActivityRules rules = new R19ActivityRules(contract);

    @Test
    void gradesPredictionAndRejectsUnknownOptions() throws Exception {
        var activity = activity("prediction-feedback", 1);
        assertTrue(rules.grade(activity, answer("{\"optionId\":\"positive-two\"}")).correct());
        var wrong = rules.grade(activity, answer("{\"optionId\":\"negative-ten\"}"));
        assertFalse(wrong.correct());
        assertTrue(wrong.feedback().contains("符号"));
        assertThrows(R19ActivityRules.Rejected.class,
                () -> rules.grade(activity, answer("{\"optionId\":\"fake\"}")));
    }

    @Test
    void gradesEachSortingModeAndValidatesFullCoverage() throws Exception {
        assertTrue(rules.grade(activity("sort-match", 1),
                answer("{\"order\":[\"decimal-02\",\"decimal-035\",\"decimal-065\"]}")).correct());
        assertFalse(rules.grade(activity("sort-match", 1),
                answer("{\"order\":[\"decimal-02\",\"decimal-065\",\"decimal-035\"]}")).correct());
        assertThrows(R19ActivityRules.Rejected.class, () -> rules.grade(activity("sort-match", 1),
                answer("{\"order\":[\"decimal-02\",\"decimal-035\",\"decimal-035\"]}")));
        assertTrue(rules.grade(activity("sort-match", 2), answer("""
                {"pairs":[{"itemId":"fraction-quarter","targetId":"decimal-025"},
                {"itemId":"fraction-half","targetId":"decimal-05"}]}
                """)).correct());
        assertFalse(rules.grade(activity("sort-match", 2), answer("""
                {"pairs":[{"itemId":"fraction-half","targetId":"decimal-025"},
                {"itemId":"fraction-quarter","targetId":"decimal-05"}]}
                """)).correct());
        assertTrue(rules.grade(activity("sort-match", 3), answer("""
                {"pairs":[{"itemId":"integer-7","targetId":"odd"},{"itemId":"integer-12","targetId":"even"},
                {"itemId":"integer-24","targetId":"even"}]}
                """)).correct());
    }

    @Test
    void acceptsOnlyBoundObjectsAndAllRequiredObservations() {
        var param = (ObjectNode) activity("parameter-experiment", 1);
        param.withObject("/completion").putArray("targetIds").add("alpha").add("x0");
        rules.validateParticipation(param, "adjust-variable", "x0");
        assertThrows(R19ActivityRules.Rejected.class,
                () -> rules.validateParticipation(param, "select-condition", "x0"));
        assertThrows(R19ActivityRules.Rejected.class,
                () -> rules.validateCompletion(param, json.createArrayNode().add("alpha")));
        assertThrows(R19ActivityRules.Rejected.class,
                () -> rules.validateCompletion(param, json.createArrayNode().add("alpha").add("x0").add("unknown")));
        rules.validateCompletion(param, json.createArrayNode().add("alpha").add("x0"));
    }

    private JsonNode activity(String component, int index) {
        return contract.read("examples/" + component + ".json").path("blocks").get(index);
    }

    private JsonNode answer(String value) throws Exception {
        return json.readTree(value);
    }
}
