package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.dto.ExamResponseDTO;
import com.cupk.aiacademy.pojo.Course;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImportServiceTest {
    @Test
    void homeworkSessionsExportUsesClassScopedAssessmentRowsOnly() {
        PermissionService permission = mock(PermissionService.class);
        HomeworkAssessmentService assignments = mock(HomeworkAssessmentService.class);
        ExamService exams = mock(ExamService.class);
        HomeworkService legacy = mock(HomeworkService.class);
        ImportService imports = new ImportService(mock(QuestionService.class), mock(PaperService.class),
                mock(HomeworkPaperService.class), exams, assignments, legacy, permission, new ObjectMapper());
        ExamResponseDTO mine = new ExamResponseDTO();
        mine.setClassId(7L);
        mine.setName("本班练习");
        ExamResponseDTO other = new ExamResponseDTO();
        other.setClassId(8L);
        other.setName("他班练习");
        when(assignments.list(2L,"练习",7L)).thenReturn(List.of(mine,other));
        var params = Map.of("teacherId","2","classId","7","keyword","练习");
        var file = imports.exportData("homework-sessions","csv",params);
        assertThat(new String(file.bytes(), StandardCharsets.UTF_8))
                .contains("作业名称","本班练习").doesNotContain("考试名称","他班练习");
        verify(permission).requireTeacherOrAdmin();
        verify(assignments).list(2L,"练习",7L);
        org.mockito.Mockito.verifyNoInteractions(exams, legacy);
    }

    @Test
    void templateGeneratesXlsxFileForQuestions() {
        PermissionService permissionService = mock(PermissionService.class);
        ImportService importService = new ImportService(
                mock(QuestionService.class),
                mock(PaperService.class),
                mock(HomeworkPaperService.class),
                mock(ExamService.class),
                mock(HomeworkAssessmentService.class),
                mock(HomeworkService.class),
                permissionService,
                new ObjectMapper()
        );

        byte[] file = importService.template("questions");

        verify(permissionService).requireTeacherOrAdmin();
        assertThat(file).isNotEmpty();
        assertThat(file[0]).isEqualTo((byte) 'P');
        assertThat(file[1]).isEqualTo((byte) 'K');
    }

    @Test
    void templateRejectsUnknownTypeWithReadableMessage() {
        ImportService importService = new ImportService(
                mock(QuestionService.class),
                mock(PaperService.class),
                mock(HomeworkPaperService.class),
                mock(ExamService.class),
                mock(HomeworkAssessmentService.class),
                mock(HomeworkService.class),
                mock(PermissionService.class),
                new ObjectMapper()
        );

        assertThatThrownBy(() -> importService.template("bad"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的导入类型");
    }

    @Test
    void questionTemplateContainsGuideAndQuestionSheets() throws Exception {
        ImportService importService = new ImportService(
                mock(QuestionService.class),
                mock(PaperService.class),
                mock(HomeworkPaperService.class),
                mock(ExamService.class),
                mock(HomeworkAssessmentService.class),
                mock(HomeworkService.class),
                mock(PermissionService.class),
                new ObjectMapper()
        );

        byte[] file = importService.template("questions");

        try (var workbook = WorkbookFactory.create(new java.io.ByteArrayInputStream(file))) {
            assertThat(workbook.getSheet("填写说明")).isNotNull();
            assertThat(workbook.getSheet("题目列表")).isNotNull();
            assertThat(workbook.getSheet("题目列表").getRow(0).getCell(0).getStringCellValue()).isEqualTo("课程ID");
            assertThat(workbook.getSheet("题目列表").getRow(0).getCell(9).getStringCellValue()).isEqualTo("正确答案");
        }
    }

    @Test
    void previewAcceptsFileUploadQuestionWithoutCorrectAnswer() throws Exception {
        PermissionService permissionService = mock(PermissionService.class);
        Course course = new Course();
        course.setTeacherId(2);
        when(permissionService.getCourse(1)).thenReturn(course);
        ImportService importService = new ImportService(
                mock(QuestionService.class),
                mock(PaperService.class),
                mock(HomeworkPaperService.class),
                mock(ExamService.class),
                mock(HomeworkAssessmentService.class),
                mock(HomeworkService.class),
                permissionService,
                new ObjectMapper()
        );

        byte[] template = importService.template("questions");
        byte[] upload;
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(template));
             var output = new ByteArrayOutputStream()) {
            var row = workbook.getSheet("题目列表").getRow(1);
            row.getCell(0).setCellValue("1");
            row.getCell(1).setCellValue("文件上传题");
            row.getCell(2).setCellValue("请上传实验报告");
            for (int column = 3; column <= 8; column++) {
                row.getCell(column).setBlank();
            }
            row.getCell(9).setBlank();
            workbook.write(output);
            upload = output.toByteArray();
        }

        var preview = importService.preview("questions", new MockMultipartFile(
                "file", "questions.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", upload));

        assertThat(preview.getTotalRows()).isEqualTo(1);
        assertThat(preview.getInvalidRows()).isZero();
        assertThat(preview.getItems().getFirst().getErrors()).isEmpty();
    }
}
