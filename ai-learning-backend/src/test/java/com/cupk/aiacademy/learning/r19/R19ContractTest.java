package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class R19ContractTest {
    private final R19Contract contract = new R19Contract(new ObjectMapper());

    @Test
    void allSevenExamplesPassRuntimeSchemaAndSemanticValidation() {
        var components = contract.findComponents();
        assertEquals(7, components.size());
        for (var component : components) {
            var lesson = contract.read(component.example());
            contract.validateLesson(lesson);
            for (var block : lesson.path("blocks")) {
                if (block.path("type").asText().equals("activity")) contract.validateActivity(block);
            }
        }
    }

    @Test
    void runtimeValidationRejectsUnknownPropertiesAndDanglingRelationships() {
        var lesson = contract.read("examples/relationship-structure.json");
        ObjectNode activity = (ObjectNode) lesson.path("blocks").get(1);
        ((ObjectNode) activity.path("config").path("edges").get(0)).put("to", "missing-node");
        assertThrows(IllegalArgumentException.class, () -> contract.validateActivity(activity));

        var parameter = contract.read("examples/parameter-experiment.json");
        ((ObjectNode) parameter.path("blocks").get(1).path("config")).put("unexpected", "example");
        assertThrows(IllegalArgumentException.class, () -> contract.validateLesson(parameter));
    }

    @Test
    void catalogAndSpecNeverAcceptUnregisteredResources() {
        assertEquals("confirm", contract.getComponentSpec("spatial-interaction", 1).component().completionMode());
        for (String id : List.of("unknown", "../../catalog.json")) {
            assertThrows(IllegalArgumentException.class, () -> contract.getComponentSpec(id, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> contract.getComponentSpec("spatial-interaction", 42));
    }
}
