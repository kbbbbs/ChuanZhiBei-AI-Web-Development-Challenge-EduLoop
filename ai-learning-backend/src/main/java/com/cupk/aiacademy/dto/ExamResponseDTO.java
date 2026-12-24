package com.cupk.aiacademy.dto;

import com.cupk.aiacademy.common.ExamStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class ExamResponseDTO {
    private Long id;
    private Long classId;
    private Long teacherId;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String teacherName;
    private String name;
    private Long paperId;
    private String paperName;
    private String description;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer durationMinutes;
    private ExamStatus status;
    private Integer maxScreenSwitches;
    private Boolean disableClipboard;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
