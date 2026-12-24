package com.cupk.aiacademy.assessment;

import com.cupk.aiacademy.assessment.AssessmentPublishService.Draft;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ExamStatus;
import com.cupk.aiacademy.common.PaperStatus;
import com.cupk.aiacademy.common.QuestionType;
import com.cupk.aiacademy.common.RecordStatus;
import com.cupk.aiacademy.dto.ExamRequestDTO;
import com.cupk.aiacademy.dto.PaperRequestDTO;
import com.cupk.aiacademy.dto.PaperRequestDTO.PaperQuestionRequest;
import com.cupk.aiacademy.dto.PaperResponseDTO;
import com.cupk.aiacademy.dto.QuestionRequestDTO;
import com.cupk.aiacademy.pojo.Question;
import com.cupk.aiacademy.service.HomeworkPaperService;
import com.cupk.aiacademy.service.PaperService;
import com.cupk.aiacademy.service.QuestionService;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@RequiredArgsConstructor
class AssessmentPreflight {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Validator validator;
    private final QuestionService bank;
    private final PaperService exams;
    private final HomeworkPaperService homework;

    record Preview(String previewId, List<String> blockers, List<String> warnings, BigDecimal totalScore,
                   List<Item> questions, String className, String paperName,
                   @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime startTime,
                   @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime endTime) {
        static Preview blocked(String reason) {
            return new Preview(null,List.of(reason),List.of(),null,List.of(),null,null,null,null);
        }
    }

    record Item(String content, BigDecimal score, QuestionType type) {}
    record Plan(Preview view, PaperRequestDTO paper, ExamRequestDTO session) {}
    private record Input(Long courseId, Long classId, String name, String description, String mode, Long paperId,
                         List<PaperQuestionRequest> questions, LocalDateTime startTime, LocalDateTime endTime,
                         Integer durationMinutes, Integer maxScreenSwitches, Boolean disableClipboard, Boolean publishNotice) {}

    Plan prepare(Draft draft, boolean lock) {
        require(draft.schemaVersion() == 1,"草稿格式已变化，请重新保存");
        Input in;
        try {
            in = json.readValue(draft.payload(),Input.class);
        } catch (JsonProcessingException e) {
            throw new BusinessException("草稿字段不完整，请核对题目和时间");
        }
        require(in != null && in.courseId()!=null && in.classId()!=null, "请选择课程和教学班");
        require(in.name()!=null && !in.name().isBlank() && in.name().length() <= 100, "请填写不超过 100 字的名称");
        require(in.description()==null || in.description().length() <= 255, "说明不能超过 255 字");
        var session = schedule(in,draft.exam());
        String suffix = lock ? " FOR UPDATE" : "";
        require(!db.queryForList("SELECT id FROM t_course WHERE id=? AND teacher_id=? AND status=1" + suffix,
                Integer.class,in.courseId(),draft.owner()).isEmpty(),"课程未发布或已不可用");
        var names = db.queryForList("""
                SELECT class_name FROM t_teaching_class
                 WHERE id=? AND course_id=? AND teacher_id=? AND status=1 AND course_open=TRUE
                """ + suffix,String.class,in.classId(),in.courseId(),draft.owner());
        require(!names.isEmpty(),"教学班不可用，请核对归属与开放状态");

        boolean reuse = "REUSE".equals(in.mode());
        require(reuse || "NEW".equals(in.mode()),"请选择新组卷或复用已有卷");
        require(reuse == (in.paperId()!=null),"请核对组卷方式与已有卷");
        var source = reuse ? existing(draft,in,suffix) : null;
        if (reuse) require("FROZEN".equals(source.getSnapshotStatus()),"该历史题卷缺少可核对的卷面，暂不能复用");
        var paper = new PaperRequestDTO();
        paper.setCourseId(in.courseId());
        paper.setTeacherId((long)draft.owner());
        paper.setName(in.name().trim());
        paper.setDescription(in.description());
        paper.setDurationMinutes(session.getDurationMinutes());
        paper.setStatus(PaperStatus.PUBLISHED);
        paper.setIgnoreWarnings(true);
        paper.setQuestions(reuse ? source.getPaperQuestions().stream().map(this::copy).toList() : in.questions());
        var links = paper.getQuestions();
        require(links != null && !links.isEmpty(),"请至少选择或自编一道题");
        require(links.stream().allMatch(row -> row!=null && row.getSortOrder()!=null && row.getRequiredAnswer()!=null),
                "请补齐题目顺序和必答设置");
        var ids = links.stream().map(PaperQuestionRequest::getQuestionId).filter(Objects::nonNull).toList();
        if (!reuse && lock && !ids.isEmpty()) lockBank(draft,in.courseId(),ids);

        var items = new ArrayList<Item>();
        var sources = new ArrayList<Question>();
        for (var link : links.stream().sorted(Comparator.comparing(PaperQuestionRequest::getSortOrder)).toList()) {
            var score = link.getScore();
            require(score!=null && score.signum()>0 && score.stripTrailingZeros().scale()<=2,
                    "每道题分值须为正数，最多保留两位小数");
            if (reuse) {
                var fixed = source.getPaperQuestions().get(items.size());
                items.add(new Item(fixed.getQuestionContent(),score,fixed.getQuestionType()));
            } else if (link.getQuestionId()!=null) {
                require(link.getSourcePaperQuestionId()==null,"新组卷请从当前题库选题");
                var question = bank.getEntityById(link.getQuestionId());
                require(Objects.equals(question.getCourseId(),in.courseId().intValue())
                        && Objects.equals(question.getTeacherId(),draft.owner())
                        && Objects.equals(question.getStatus(),RecordStatus.ACTIVE.getCode()), "题目已失效或不属于本课程");
                sources.add(question);
                items.add(new Item(question.getTitle(),score,QuestionType.fromStorageValue(question.getQuestionType())));
            } else {
                var inline = link.getInlineQuestion();
                validateInline(inline);
                items.add(new Item(inline.getContent(),score,inline.getType()));
            }
        }
        var diagnostics = draft.exam() ? exams.preflight(paper) : homework.preflight(paper);
        var total = diagnostics.getTotalScore();
        require(total.compareTo(new BigDecimal("9999.99"))<=0, "题卷总分不可超过 9999.99 分");
        if (reuse) require(source.getTotalScore()!=null && total.compareTo(source.getTotalScore())==0,
                "原卷题目分值合计已变化，请先检查题卷");
        var warnings = new ArrayList<String>();
        if (diagnostics.getWarningCodes().contains("TOTAL_NOT_100")) warnings.add("总分不是 100 分");
        if (diagnostics.getWarningCodes().contains("MISSING_TYPES")) warnings.add("未覆盖全部题型");
        // Never send source answers to the browser. Even answer-only edits invalidate an old review.
        var previewId = fingerprint(List.of(draft,names.getFirst(),reuse ? source : "NEW",sources,warnings));
        var view = new Preview(previewId,List.of(),warnings,total,items,names.getFirst(),reuse ? source.getName() : paper.getName(),session.getStartTime(),session.getEndTime());
        return new Plan(view,paper,session);
    }

    private ExamRequestDTO schedule(Input in, boolean exam) {
        var start = in.startTime();
        require(start!=null,"请填写开始时间");
        require(!exam || (in.durationMinutes()!=null && in.durationMinutes()>0),"考试时长必须大于零");
        require(exam || in.endTime()!=null,"请填写作业截止时间");
        require(!exam || in.maxScreenSwitches()==null || in.maxScreenSwitches()>=0,"允许切屏次数不能为负数");
        var request = new ExamRequestDTO();
        try {
            var end = exam ? start.plusMinutes(in.durationMinutes()) : in.endTime();
            require(start.isBefore(end) && end.isAfter(LocalDateTime.now()),"结束时间须晚于开始时间且尚未截止");
            require(start.getYear()>=1000 && end.getYear()<=9999,"日期超出可用范围");
            request.setStartTime(start);
            request.setEndTime(end);
            request.setDurationMinutes(exam ? in.durationMinutes() : Math.toIntExact((Duration.between(start,end).getSeconds()+59)/60));
        } catch (DateTimeException | ArithmeticException invalid) {
            throw new BusinessException("作答时长超出可用范围");
        }
        request.setName(in.name().trim());
        request.setDescription(in.description());
        request.setStatus(ExamStatus.PUBLISHED);
        request.setClassId(in.classId());
        request.setPaperId(in.paperId());
        if (exam && in.maxScreenSwitches()!=null) request.setMaxScreenSwitches(in.maxScreenSwitches());
        request.setDisableClipboard(exam && Boolean.TRUE.equals(in.disableClipboard()));
        request.setPublishNotice(exam && Boolean.TRUE.equals(in.publishNotice()));
        return request;
    }

    private PaperResponseDTO existing(Draft draft, Input in, String lock) {
        String table = draft.exam() ? "t_exam_paper" : "t_homework_paper";
        var found = db.queryForList("SELECT id FROM " + table +
                " WHERE id=? AND teacher_id=? AND course_id=? AND status=1" + lock,
                Integer.class,in.paperId(),draft.owner(),in.courseId());
        require(!found.isEmpty(),"已有卷未启用、已归档或不属于当前课程");
        if (!lock.isEmpty()) db.queryForList("SELECT id FROM " + table + "_question WHERE paper_id=? FOR UPDATE",
                Integer.class,in.paperId());
        return draft.exam() ? exams.getById(in.paperId()) : homework.getById(in.paperId());
    }

    private PaperQuestionRequest copy(PaperResponseDTO.PaperQuestionResponse row) {
        var item = new PaperQuestionRequest();
        item.setQuestionId(row.getQuestionId());
        item.setSourcePaperQuestionId(row.getId());
        item.setScore(row.getScore());
        item.setSortOrder(row.getSortOrder());
        item.setRequiredAnswer(row.getRequiredAnswer());
        return item;
    }

    void checkResolvedQuestions(Draft draft, PaperResponseDTO paper) {
        // Paper services can deduplicate inline questions against existing bank rows.
        lockBank(draft,paper.getCourseId(),paper.getPaperQuestions().stream()
                .map(PaperResponseDTO.PaperQuestionResponse::getQuestionId).toList());
    }

    private void lockBank(Draft draft, long course, List<Long> ids) {
        var locked = new NamedParameterJdbcTemplate(db).queryForList("""
                SELECT id FROM t_question WHERE teacher_id=:owner AND course_id=:course AND status=1
                  AND id IN (:ids) ORDER BY id FOR UPDATE
                """, Map.of("owner",draft.owner(),"course",course,"ids",ids),Long.class);
        require(!ids.isEmpty() && locked.size()==ids.size(),"题目失效或重复，请检查题卷");
    }

    private void validateInline(QuestionRequestDTO item) {
        require(item!=null,"题目为空，请重新选题");
        boolean upload = item.getType()==QuestionType.FILE_UPLOAD;
        for (var violation : validator.validate(item)) {
            if (upload && violation.getPropertyPath().toString().equals("answers")) continue;
            throw new BusinessException("请补齐自编题的题干、难度、选项及答案");
        }
        if (item.getType()==QuestionType.SINGLE_CHOICE || item.getType()==QuestionType.TRUE_FALSE
                || item.getType()==QuestionType.MULTIPLE_CHOICE) {
            require(item.getOptions()!=null && item.getOptions().size()>=2,"选择题至少需要两个选项");
            var keys = new HashSet<String>();
            for (var option : item.getOptions())
                require(option!=null && keys.add(option.getOptionKey()),"选项编号不可为空或重复");
            for (var answer : item.getAnswers())
                require(answer!=null && keys.remove(answer.getAnswerContent()),"正确答案应指向不同的有效选项");
        }
    }

    private String fingerprint(Object input) {
        try {
            var bytes = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(input));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException | JsonProcessingException e) {
            throw new IllegalStateException("无法读取发布快照",e);
        }
    }

    private static void require(boolean allowed,String message) {
        if (!allowed) throw new BusinessException(message);
    }
}
