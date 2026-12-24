package com.cupk.aiacademy.dto;

import com.cupk.aiacademy.common.Difficulty;
import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.common.RecordStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class QuestionResponseDTO {
    private Long id;
    private Long courseId;
    private Long teacherId;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String teacherName;
    private String content;
    private QuestionType type;
    private Difficulty difficulty;
    private String knowledgePoint;
    private String analysis;
    private RecordStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<OptionResponse> options;
    private List<AnswerResponse> answers;

    @Getter
    @Setter
    public static class OptionResponse {
        private Long id;
        private String optionKey;
        private String optionContent;
        private Integer sortOrder;
    }

    @Getter
    @Setter
    public static class AnswerResponse {
        private Long id;
        private String answerContent;
        private Integer sortOrder;
    }
}
