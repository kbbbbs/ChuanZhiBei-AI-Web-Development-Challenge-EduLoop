package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class R19LessonSnapshotTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void legacyMarkdownKeepsItsTypeWhenReloadedBesideAnInteractiveLesson() throws Exception {
        var markdown = new R19ReleaseStore.LessonSnapshot(7, 4, "机器学习", null, "导读", 2700,
                "markdown", null, null, null, "普通导读", null);
        var activity = new R19ReleaseStore.LessonSnapshot(8, 4, "机器学习", null, "实验", 2700,
                "markdown", null, null, null, null, json.createObjectNode().put("schemaVersion", 2));
        var snapshots = json.readValue(json.writeValueAsBytes(java.util.List.of(markdown,activity)),
                R19ReleaseStore.LessonSnapshot[].class);
        assertNull(snapshots[0].canonical(), "legacy lessons must skip R19 projection");
        assertEquals(markdown, snapshots[0]);
        assertEquals(activity, snapshots[1]);
    }
}
