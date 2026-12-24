package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class R19VisualConfigValidatorTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void spatialRequiresValidRangesNondegenerateLinesAndKnownObservationTargets() throws IOException {
        ObjectNode config = config("spatial-interaction");
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateSpatial(config));

        ObjectNode invertedRange = config.deepCopy();
        ((ObjectNode) invertedRange.get("viewport")).put("xMin", 6);
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(invertedRange));

        ObjectNode outOfBounds = config.deepCopy();
        ((ObjectNode) outOfBounds.at("/points/0")).put("y", 4);
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(outOfBounds));

        ObjectNode zeroNormal = config.deepCopy();
        ((ObjectNode) zeroNormal.at("/lines/0")).put("a", 0);
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(zeroNormal));

        ObjectNode unknownPoint = config.deepCopy();
        ((ObjectNode) unknownPoint.at("/observations/0")).put("pointId", "missing-point");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(unknownPoint));

        ObjectNode unsupportedPointField = config.deepCopy();
        ((ObjectNode) unsupportedPointField.at("/points/0")).put("grading", "must not be projected");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(unsupportedPointField));
    }

    @Test
    void spatialChecksMovedLineGridAndMovableVariableBudget() throws IOException {
        ObjectNode config = config("spatial-interaction");
        ObjectNode line = (ObjectNode) config.at("/lines/0");
        line.put("movable", true).putObject("offsetRange").put("min", -3).put("max", 0).put("step", 1);
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateSpatial(config));
        line.put("c", -1.5);
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(config));
        line.put("c", -2);

        ArrayNode points = (ArrayNode) config.get("points");
        for (int i = 2; i <= 4; i++) {
            points.add(((ObjectNode) points.get(0)).deepCopy().put("id", "point-" + i));
        }
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateSpatial(config));
        line.put("movable", false).remove("offsetRange");
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateSpatial(config));
    }

    @Test
    void relationshipAllowsGraphCyclesButTreeRequiresOneConnectedRoot() throws IOException {
        ObjectNode config = config("relationship-structure");
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateRelationship(config));

        ObjectNode disconnected = config.deepCopy();
        ((ArrayNode) disconnected.get("edges")).remove(1);
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(disconnected));

        ObjectNode cycle = config.deepCopy();
        ((ArrayNode) cycle.get("edges")).addObject().put("id", "feedback-edge").put("label", "返回")
                .put("source", "section").put("target", "book");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(cycle));
        cycle.put("layout", "graph").remove("initialExpanded");
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateRelationship(cycle));
    }

    @Test
    void relationshipRejectsUnknownReferencesDuplicateIdsAndOversizedArray() throws IOException {
        ObjectNode config = config("relationship-structure");

        ObjectNode unknownNode = config.deepCopy();
        ((ObjectNode) unknownNode.at("/edges/0")).put("target", "missing-node");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(unknownNode));

        ObjectNode duplicateId = config.deepCopy();
        ((ObjectNode) duplicateId.at("/edges/1")).put("id", "book-chapter");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(duplicateId));

        ObjectNode unknownExpandedId = config.deepCopy();
        ((ArrayNode) unknownExpandedId.get("initialExpanded")).add("missing-node");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(unknownExpandedId));

        config.put("layout", "graph").remove("initialExpanded");
        ArrayNode nodes = (ArrayNode) config.get("nodes");
        while (nodes.size() < 30) nodes.addObject().put("id", "node-" + nodes.size()).put("label", "节点");
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateRelationship(config));
        nodes.addObject().put("id", "extra-node").put("label", "超出上限的节点");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(config));
        nodes.remove(nodes.size() - 1);

        ArrayNode edges = (ArrayNode) config.get("edges");
        while (edges.size() < 60) edges.addObject().put("id", "edge-" + edges.size()).put("label", "关系")
                .put("source", "book").put("target", "chapter");
        assertDoesNotThrow(() -> R19VisualConfigValidator.validateRelationship(config));
        edges.addObject().put("id", "extra-edge").put("label", "超出上限的关系")
                .put("source", "book").put("target", "chapter");
        assertThrows(IllegalArgumentException.class, () -> R19VisualConfigValidator.validateRelationship(config));
    }

    private ObjectNode config(String component) throws IOException {
        try (var input = getClass().getClassLoader().getResourceAsStream("learning-content/r19/examples/" + component + ".json")) {
            return (ObjectNode) mapper.readTree(input).at("/blocks/1/config");
        }
    }
}
