package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.learning.r19.R19Generation.Activity;
import com.cupk.aiacademy.learning.r19.R19Generation.Draft;
import com.cupk.aiacademy.learning.r19.R19Generation.Editorial;
import com.cupk.aiacademy.learning.r19.R19Generation.Section;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

@Component
public class R19DraftEditor {
    private static final Set<String> ACTIVITY_FIELDS = Set.of(
            "title", "objective", "instructions", "fallback", "componentId", "componentVersion", "config");
    private final R19Contract contract;
    private final ObjectMapper json;

    public R19DraftEditor(R19Contract contract, ObjectMapper json) {
        this.contract = contract;
        this.json = json;
    }

    public Draft edit(Draft draft, List<Operation> operations) {
        if (operations == null || operations.isEmpty() || operations.size() > 30) throw invalid("请选择有效的编辑操作");
        var edit = new Edit(draft);
        for (var operation : operations) {
            if (operation == null || operation.type() == null) throw invalid("编辑操作缺少类型");
            switch (operation.type()) {
                case "rename-lesson" -> {
                    edit.title = text(operation.title(), 120, "课时标题");
                    edit.confirmed.remove(draft.lessonId());
                }
                case "edit-section" -> {
                    int index = indexOf(edit.sections, operation.targetId(), Section::id);
                    var previous = edit.sections.get(index);
                    edit.sections.set(index, new Section(previous.id(),
                            operation.title() == null ? previous.title() : text(operation.title(), 120, "小节标题"),
                            operation.markdown() == null ? previous.markdown() : text(operation.markdown(), 100_000, "小节讲解"),
                            previous.origins(), previous.activities()));
                    edit.invalidateSection(previous);
                }
                case "insert-section" -> {
                    var section = new Section("section-" + UUID.randomUUID(), text(operation.title(), 120, "小节标题"),
                            text(operation.markdown(), 100_000, "小节讲解"), List.of(), List.of());
                    insert(edit.sections, section, operation.afterId(), Section::id);
                    edit.confirmed.remove(draft.lessonId());
                }
                case "delete-section", "move-section" -> {
                    var section = edit.sections.remove(indexOf(edit.sections, operation.targetId(), Section::id));
                    if ("move-section".equals(operation.type())) insert(edit.sections, section, operation.afterId(), Section::id);
                    edit.invalidateSection(section);
                    edit.confirmed.remove(draft.lessonId());
                }
                case "edit-activity" -> {
                    var location = locate(edit.sections, operation.targetId());
                    Activity updated = buildActivity(location.activity(), operation.activity(), edit);
                    edit.replaceActivity(location, updated);
                }
                case "insert-activity" -> {
                    var activity = buildActivity(null, operation.activity(), edit);
                    edit.insertActivity(operation.sectionId(), operation.afterId(), activity);
                    edit.confirmed.remove(draft.lessonId());
                }
                case "delete-activity", "move-activity" -> {
                    var location = locate(edit.sections, operation.targetId());
                    edit.replaceActivity(location, null);
                    if ("move-activity".equals(operation.type())) {
                        edit.insertActivity(operation.sectionId(), operation.afterId(), location.activity());
                    }
                    edit.confirmed.remove(draft.lessonId());
                }
                default -> throw invalid("不支持此编辑操作");
            }
        }
        return edit.finish();
    }

    public Draft restore(Draft current, Draft history, String activityId, String sectionId, String afterId) {
        if (!current.lessonId().equals(history.lessonId())) throw invalid("历史内容属于其他课时");
        var edit = new Edit(current);
        if (activityId == null || activityId.isBlank()) {
            edit.title = history.title();
            edit.sections.clear();
            for (Section section : history.sections()) {
                var activities = section.activities().stream()
                        .map(activity -> restoredActivity(activity, edit)).toList();
                edit.sections.add(new Section(section.id(), section.title(), section.markdown(), section.origins(), activities));
            }
            edit.confirmed.clear();
        } else {
            var previous = locate(history.sections(), activityId);
            var existing = find(current.sections(), activityId);
            var activity = restoredActivity(previous.activity(), edit);
            if (existing != null && sectionId == null) {
                edit.replaceActivity(existing, activity);
            } else {
                if (existing != null) edit.replaceActivity(existing, null);
                Section original = history.sections().get(previous.sectionIndex());
                String anchor = previous.activityIndex() == 0 ? null : original.activities().get(previous.activityIndex() - 1).id();
                edit.insertActivity(sectionId == null ? original.id() : sectionId, sectionId == null ? anchor : afterId, activity);
            }
            edit.confirmed.remove(current.lessonId());
        }
        return edit.finish();
    }

    public Draft rewriteSections(Draft current, Draft proposed, String sectionId) {
        var edit = new Edit(current);
        if (sectionId != null) {
            if (proposed.sections().size() != 1) throw invalid("请重新生成单个小节");
            int index = indexOf(edit.sections, sectionId, Section::id);
            var before = edit.sections.get(index);
            edit.invalidateSection(before);
            edit.sections.set(index, rewriteSection(before, proposed.sections().getFirst(), edit));
        } else {
            var previous = List.copyOf(edit.sections);
            edit.sections.clear();
            for (int index = 0; index < proposed.sections().size(); index++) {
                var section = proposed.sections().get(index);
                edit.sections.add(index < previous.size() ? rewriteSection(previous.get(index), section, edit) : section);
            }
            edit.confirmed.clear();
        }
        return edit.finish();
    }

    private Section rewriteSection(Section before, Section proposed, Edit edit) {
        var activities = new ArrayList<Activity>();
        for (int i = 0; i < proposed.activities().size(); i++) {
            Activity generated = proposed.activities().get(i);
            if (i < before.activities().size()) {
                var stableId = before.activities().get(i).id();
                var block = generated.block() == null ? null : generated.block().deepCopy().put("id", stableId);
                generated = new Activity(stableId, generated.title(), generated.componentId(), generated.objective(),
                        generated.reason(), generated.origins(), generated.status(), block, generated.errors(), 0, 0);
                generated = restoredActivity(generated, edit);
            }
            activities.add(generated);
        }
        return new Section(before.id(), proposed.title(), proposed.markdown(), proposed.origins(), activities);
    }

    public Draft rewriteActivity(Draft current, Activity generated) {
        var edit = new Edit(current);
        edit.replaceActivity(locate(current.sections(), generated.id()), restoredActivity(generated, edit));
        return edit.finish();
    }

    public Draft review(Draft draft) {
        if (draft.hasPendingWork()) throw invalid("先处理待生成或待修复的活动，再确认课时");
        contract.validateLesson(canonical(draft));
        return new Draft(draft.lessonId(), draft.title(), draft.sections(),
                new Editorial(draft.editorial().protectedEdits(), reviewIds(draft), draft.editorial().activityVersions()));
    }

    public boolean isReviewed(Draft draft) {
        return draft != null && !draft.hasPendingWork() && draft.editorial().confirmed().containsAll(reviewIds(draft));
    }

    public ObjectNode canonical(Draft draft) {
        var result = json.createObjectNode().put("schemaVersion", 2).put("lessonId", draft.lessonId()).put("title", draft.title());
        var blocks = result.putArray("blocks");
        for (var section : draft.sections()) {
            var markdown = blocks.addObject().put("type", "markdown").put("id", section.id()).put("title", section.title())
                    .put("content", section.markdown());
            markdown.set("origins", json.valueToTree(section.origins()));
            section.activities().stream().filter(activity -> "GENERATED".equals(activity.status()) && activity.block() != null)
                    .forEach(activity -> blocks.add(activity.block().deepCopy()));
        }
        return result;
    }

    private Activity buildActivity(Activity previous, JsonNode changes, Edit edit) {
        if (changes == null || !changes.isObject() || changes.isEmpty()
                || changes.propertyStream().anyMatch(field -> !ACTIVITY_FIELDS.contains(field.getKey()))) {
            throw invalid("活动编辑包含无法识别的字段");
        }
        ObjectNode block = previous == null || previous.block() == null ? json.createObjectNode() : previous.block().deepCopy();
        changes.fields().forEachRemaining(field -> block.set(field.getKey(), field.getValue().deepCopy()));
        String id = previous == null ? "activity-" + UUID.randomUUID() : previous.id();
        String componentId = block.path("componentId").asText(previous == null ? "" : previous.componentId());
        int componentVersion = block.path("componentVersion").asInt(1);
        var component = contract.getComponentSpec(componentId, componentVersion).component();
        int contentVersion = edit.allocateVersion(id, block.path("activityVersion").asInt());
        List<JsonNode> origins = previous == null ? List.of(json.createObjectNode().put("type", "teaching-example")) : previous.origins();
        block.put("type", "activity").put("id", id).put("componentId", componentId).put("componentVersion", componentVersion)
                .put("activityVersion", contentVersion)
                .put("title", text(block.path("title").asText(previous == null ? null : previous.title()), 120, "活动标题"))
                .put("objective", text(block.path("objective").asText(previous == null ? null : previous.objective()), 4000, "活动目标"))
                .put("instructions", text(block.path("instructions").textValue(), 4000, "操作说明"))
                .put("fallback", text(block.path("fallback").textValue(), 4000, "替代说明"));
        block.putObject("completion").put("mode", component.completionMode());
        block.set("origins", json.valueToTree(origins));
        contract.validateActivity(block);
        return new Activity(id, block.path("title").textValue(), componentId, block.path("objective").textValue(),
                previous == null ? "" : previous.reason(), origins, "GENERATED", block, List.of(), 0, 0);
    }

    private Activity restoredActivity(Activity source, Edit edit) {
        if (source.block() == null) {
            return new Activity(source.id(), source.title(), source.componentId(), source.objective(), source.reason(),
                    source.origins(), "FAILED", null, source.errors(), 0, 0);
        }
        var block = source.block().deepCopy();
        block.put("activityVersion", edit.allocateVersion(source.id(), block.path("activityVersion").asInt()));
        contract.validateActivity(block);
        return new Activity(source.id(), source.title(), source.componentId(), source.objective(), source.reason(),
                source.origins(), "GENERATED", block, List.of(), 0, 0);
    }

    private static Set<String> reviewIds(Draft draft) {
        var ids = new HashSet<String>();
        ids.add(draft.lessonId());
        for (var section : draft.sections()) {
            ids.add(section.id());
            section.activities().forEach(activity -> ids.add(activity.id()));
        }
        return ids;
    }

    private static ActivityLocation locate(List<Section> sections, String id) {
        var found = find(sections, id);
        if (found == null) throw invalid("操作目标已不存在或属于另一课时");
        return found;
    }

    private static ActivityLocation find(List<Section> sections, String id) {
        for (int s = 0; s < sections.size(); s++) {
            List<Activity> activities = sections.get(s).activities();
            for (int a = 0; a < activities.size(); a++) {
                if (Objects.equals(id, activities.get(a).id())) return new ActivityLocation(s, a, activities.get(a));
            }
        }
        return null;
    }

    private static <T> int indexOf(List<T> items, String id, Function<T, String> key) {
        for (int i = 0; i < items.size(); i++) if (Objects.equals(id, key.apply(items.get(i)))) return i;
        throw invalid("操作目标或插入位置已不存在，请重新选择");
    }

    private static <T> void insert(List<T> items, T item, String afterId, Function<T, String> key) {
        items.add(afterId == null ? 0 : indexOf(items, afterId, key) + 1, item);
    }

    private static EditException invalid(String message) { return new EditException(message); }

    public static class EditException extends IllegalArgumentException {
        public EditException(String message) { super(message); }
    }

    private static String text(String value, int max, String label) {
        if (value == null || value.isBlank() || value.length() > max) throw invalid("请填写有效的" + label);
        return value.strip();
    }

    public record Operation(String type, String targetId, String sectionId, String afterId,
                            String title, String markdown, JsonNode activity) {}
    private record ActivityLocation(int sectionIndex, int activityIndex, Activity activity) {}

    private final class Edit {
        private final String lessonId;
        private String title;
        private final List<Section> sections;
        private final Set<String> confirmed;
        private final Map<String, Integer> versions;

        private Edit(Draft draft) {
            lessonId = draft.lessonId();
            title = draft.title();
            sections = new ArrayList<>(draft.sections());
            confirmed = new HashSet<>(draft.editorial().confirmed());
            versions = new HashMap<>(draft.editorial().activityVersions());
            for (Section section : sections) for (Activity slot : section.activities()) {
                versions.merge(slot.id(), slot.block() == null ? 0 : slot.block().path("activityVersion").asInt(), Math::max);
            }
        }

        private int allocateVersion(String activityId, int previous) {
            int next = Math.addExact(Math.max(previous, versions.getOrDefault(activityId, 0)), 1);
            versions.put(activityId, next);
            return next;
        }

        private void invalidateSection(Section section) {
            confirmed.remove(section.id());
            section.activities().forEach(activity -> confirmed.remove(activity.id()));
        }

        private void replaceActivity(ActivityLocation location, Activity updated) {
            var section = sections.get(location.sectionIndex());
            var activities = new ArrayList<>(section.activities());
            if (updated == null) activities.remove(location.activityIndex());
            else activities.set(location.activityIndex(), updated);
            sections.set(location.sectionIndex(), new Section(section.id(), section.title(), section.markdown(), section.origins(), activities));
            confirmed.remove(location.activity().id());
            confirmed.remove(section.id());
        }

        private void insertActivity(String sectionId, String anchor, Activity activity) {
            int index = indexOf(sections, sectionId, Section::id);
            var section = sections.get(index);
            var activities = new ArrayList<>(section.activities());
            insert(activities, activity, anchor, Activity::id);
            sections.set(index, new Section(section.id(), section.title(), section.markdown(), section.origins(), activities));
            confirmed.remove(section.id());
            confirmed.remove(activity.id());
        }

        private Draft finish() {
            if (sections.isEmpty() || sections.size() > 30 || sections.stream().anyMatch(section -> section.activities().size() > 12)) {
                throw invalid("课时至少保留一个小节，最多支持 30 个小节，每节至多 12 个活动");
            }
            var result = new Draft(lessonId, title, sections, new Editorial(true, confirmed, versions));
            contract.validateLesson(canonical(result));
            return result;
        }
    }
}
