package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.common.Difficulty;
import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.common.RecordStatus;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.cupk.aiacademy.assessment.AssessmentDraftService.DraftException;

/** Save incomplete work, but never coerce identifiers, accept extra fields or store a second owner. */
record AssessmentDraftInput(String kind, String clientDraftId, int step, Integer courseId, Integer classId,
                            String mode, Integer paperId, Set<Integer> questionIds, String payload) {
    private static final int MAX_PAYLOAD = 1024 * 1024;
    private static final Set<String> CREATE = Set.of("kind","clientDraftId","step","payload");
    private static final Set<String> UPDATE = Set.of("expectedRevision","step","payload");
    private static final Set<String> PAYLOAD = Set.of("courseId","classId","mode","paperId","name","description",
            "questions","startTime","endTime","durationMinutes","maxScreenSwitches","disableClipboard","publishNotice");
    private static final Set<String> QUESTION = Set.of("questionId","questionContent","questionType","inlineQuestion",
            "sortOrder","score","requiredAnswer");
    private static final Set<String> INLINE = Set.of("type","difficulty","knowledgePoint","content","analysis",
            "status","options","answers","courseId");
    private static final Set<String> OPTION = Set.of("optionKey","optionContent","sortOrder");
    private static final Set<String> ANSWER = Set.of("answerContent","sortOrder");

    static void validateKind(String kind) {
        require("EXAM".equals(kind) || "HOMEWORK".equals(kind), "请选择作业或考试");
    }

    static long expectedRevision(JsonNode body, boolean discard) {
        fields(body, discard ? Set.of("expectedRevision") : UPDATE);
        JsonNode value = body.path("expectedRevision");
        require(value.isIntegralNumber() && value.canConvertToLong() && value.asLong() > 0, "草稿版本无效");
        return value.longValue();
    }

    static AssessmentDraftInput parse(JsonNode body, String existingKind) {
        fields(body, existingKind == null ? CREATE : UPDATE);
        String kind = existingKind;
        String clientId = null;
        if (existingKind == null) {
            kind = text(body,"kind",16);
            validateKind(kind);
            clientId = text(body,"clientDraftId",80);
            require(clientId != null && clientId.matches("[A-Za-z0-9._:-]+"), "草稿标识不合法");
        }
        Integer step = integer(body, "step", 1);
        require(step != null && step <= 4, "向导步骤应为 1 至 4");
        JsonNode payload = body.path("payload");
        fields(payload, PAYLOAD);
        require(!payload.isEmpty(), "请先编辑草稿");
        String serialized = payload.toString();
        require(serialized.getBytes(StandardCharsets.UTF_8).length <= MAX_PAYLOAD, "草稿超过 1 MB，请精简题目");
        Integer course = integer(payload, "courseId", 1);
        Integer group = integer(payload, "classId", 1);
        Integer paper = integer(payload, "paperId", 1);
        String mode = text(payload, "mode", 16);
        require(mode == null || Set.of("NEW", "REUSE").contains(mode), "组卷方式不合法");
        require(paper == null || "REUSE".equals(mode), "只有复用题卷时可指定已有卷");
        text(payload, "name", 200);
        text(payload, "description", 1000);
        integer(payload, "durationMinutes", 0);
        integer(payload, "maxScreenSwitches", 0);
        bool(payload,"disableClipboard");
        bool(payload,"publishNotice");
        for (String key : List.of("startTime","endTime")) {
            String value = text(payload,key,32);
            if (value == null || value.isEmpty()) continue;
            try {
                LocalDateTime.parse(value);
            } catch (DateTimeParseException e) {
                throw invalid("时间格式不正确");
            }
        }

        var ids = new HashSet<Integer>();
        for (JsonNode question : array(payload,"questions",500)) {
            require(!"REUSE".equals(mode), "复用已有题卷时不能改写原题目");
            fields(question, QUESTION);
            Integer questionId = integer(question,"questionId",1);
            if (questionId != null) ids.add(questionId);
            text(question,"questionContent",500);
            enumeration(question,"questionType",QuestionType.class);
            integer(question,"sortOrder",1);
            bool(question,"requiredAnswer");
            if (question.hasNonNull("score")) {
                var score = question.get("score");
                require(score.isNumber() && Double.isFinite(score.doubleValue()), "题目分值应为数字");
            }
            if (question.hasNonNull("inlineQuestion")) {
                require(questionId == null, "请分别保存题库题和自编题");
                inline(question.get("inlineQuestion"),course);
            }
        }
        require(course != null || group == null && paper == null && ids.isEmpty(), "请先选择课程");
        return new AssessmentDraftInput(kind,clientId,step,course,group,mode,paper,ids,serialized);
    }

    private static void inline(JsonNode q, Integer course) {
        fields(q, INLINE);
        Integer given = integer(q, "courseId", 1);
        require(given == null || given.equals(course), "自编题与课程不匹配");
        enumeration(q,"type",QuestionType.class);
        enumeration(q,"difficulty",Difficulty.class);
        enumeration(q,"status",RecordStatus.class);
        text(q,"content",500);
        text(q,"knowledgePoint",200);
        text(q,"analysis",1000);
        for (JsonNode option : array(q,"options",100)) {
            fields(option,OPTION);
            text(option,"optionKey",8);
            text(option,"optionContent",300);
            integer(option,"sortOrder",1);
        }
        for (JsonNode answer : array(q,"answers",100)) {
            fields(answer,ANSWER);
            text(answer,"answerContent",500);
            integer(answer,"sortOrder",1);
        }
    }

    private static void fields(JsonNode object, Set<String> accepted) {
        require(object != null && object.isObject(),"草稿格式错误");
        object.fieldNames().forEachRemaining(key -> require(accepted.contains(key),"草稿含不支持的字段，请刷新再试"));
    }

    private static Integer integer(JsonNode obj, String key, int min) {
        if (!obj.hasNonNull(key)) return null;
        var value = obj.get(key);
        require(value.isIntegralNumber() && value.canConvertToInt() && value.intValue() >= min, "草稿中的编号或整数不合法");
        return value.intValue();
    }

    private static String text(JsonNode obj, String key, int max) {
        if (!obj.hasNonNull(key)) return null;
        var value = obj.get(key);
        require(value.isTextual() && value.textValue().length() <= max,"请检查草稿文本的格式与长度");
        return value.textValue();
    }

    private static void bool(JsonNode obj, String key) {
        require(!obj.hasNonNull(key) || obj.get(key).isBoolean(),"开关设置必须为布尔值");
    }

    private static <E extends Enum<E>> void enumeration(JsonNode obj, String key, Class<E> type) {
        String value = text(obj,key,32);
        require(value == null || Arrays.stream(type.getEnumConstants()).anyMatch(e -> e.name().equals(value)),
                "请检查题型、难度和状态");
    }

    private static Iterable<JsonNode> array(JsonNode obj, String key, int limit) {
        if (!obj.hasNonNull(key)) return List.of();
        var value = obj.get(key);
        require(value.isArray() && value.size() <= limit,"请检查题目、选项或答案的数量");
        return value;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw invalid(message);
    }

    private static DraftException invalid(String message) {
        return new DraftException("400",message);
    }
}
