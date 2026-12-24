package com.cupk.aiacademy.dto;

import com.cupk.aiacademy.common.PaperStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class PaperResponseDTO {
    private Long id;
    private Long sourcePaperId;
    private String snapshotStatus;
    private String snapshotMessage;
    private Long courseId;
    private Long teacherId;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String teacherName;
    private String name;
    private String description;
    private BigDecimal totalScore;
    private Integer durationMinutes;
    private PaperStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<PaperQuestionResponse> paperQuestions;

    @Getter
    @Setter
    public static class PaperQuestionResponse {
        private Long id;
        private Long sourcePaperQuestionId;
        private Long questionId;
        private com.cupk.aiacademy.common.QuestionType questionType;
        private String questionContent;
        private Integer sortOrder;
        private BigDecimal score;
        private Boolean requiredAnswer;
    }
}
