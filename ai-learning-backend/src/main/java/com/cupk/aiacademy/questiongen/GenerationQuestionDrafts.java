package com.cupk.aiacademy.questiongen;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.dto.QuestionRequestDTO;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Keep generation evidence and server-issued identifiers out of editable question fields. */
final class GenerationQuestionDrafts {
    private static final String REFERENCE = "\n\n### 生成参考资料（供教师核验）\n\n";
    private static final Set<String> EDITABLE = Set.of(
            "content", "type", "difficulty", "options", "answers", "knowledgePoint", "analysis");
    private final ObjectMapper mapper;
    private final Validator validator;

    GenerationQuestionDrafts(ObjectMapper json, Validator validator) {
        this.mapper = json.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        this.validator = validator;
    }

    // Older generation tasks stored the entire teacher-only context at the end of the analysis.
    static void separateReference(Map<String,Object> row) {
        if (row.get("analysis") instanceof String text) {
            int index = text.indexOf(REFERENCE);
            if (index >= 0) {
                row.put("analysis", text.substring(0,index));
                row.put("generationReference", text.substring(index + REFERENCE.length()));
            }
        }
    }

    static Map<String,Object> edit(Map<String,Object> before, Map<String,Object> input) {
        if (Boolean.TRUE.equals(before.get("saved"))) return before;
        var result = new LinkedHashMap<>(before);
        for (String key : EDITABLE) {
            if (input.containsKey(key)) result.put(key, input.get(key));
        }
        // Do not allow a stale client to copy the context block back into the bank.
        if (result.get("analysis") instanceof String text && text.contains(REFERENCE)) {
            result.put("analysis", text.substring(0,text.indexOf(REFERENCE)));
        }
        if (!result.equals(before)) result.remove("saveError");
        return result;
    }

    QuestionRequestDTO forBank(Map<String,Object> draft, Map<String,Object> task) {
        var plain = new LinkedHashMap<>(draft);
        plain.keySet().retainAll(EDITABLE);
        QuestionRequestDTO request;
        try {
            request = mapper.convertValue(plain, QuestionRequestDTO.class);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("题型、选项或答案格式不正确，请修改后重试");
        }
        request.setCourseId(((Number) task.get("course_id")).longValue());
        request.setTeacherId(((Number) task.get("teacher_id")).longValue());
        if (!validator.validate(request).isEmpty() || request.getAnswers().stream().anyMatch(Objects::isNull)) {
            throw new BusinessException("请核对题干、难度、答案和解析的内容及长度");
        }
        QuestionType type = request.getType();
        if (type == QuestionType.FILE_UPLOAD) throw new BusinessException("暂不支持自动生成文件题");
        if (type == QuestionType.SINGLE_CHOICE || type == QuestionType.MULTIPLE_CHOICE || type == QuestionType.TRUE_FALSE) {
            var options = request.getOptions();
            if (options == null || options.size() < 2) throw new BusinessException("选择题需要至少两个选项");
            var keys = new HashSet<String>();
            for (var option : options) {
                if (option == null || !keys.add(option.getOptionKey())) throw new BusinessException("请提供不重复的选项编号");
            }
            var answers = new HashSet<String>();
            for (var answer : request.getAnswers()) {
                if (!keys.contains(answer.getAnswerContent()) || !answers.add(answer.getAnswerContent())) {
                    throw new BusinessException("正确答案必须对应题目中的选项，且不能重复");
                }
            }
        }
        return request;
    }
}
