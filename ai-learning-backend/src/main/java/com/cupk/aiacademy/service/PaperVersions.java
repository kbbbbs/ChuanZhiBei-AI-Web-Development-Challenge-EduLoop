package com.cupk.aiacademy.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cupk.aiacademy.common.*;
import com.cupk.aiacademy.dto.PaperRequestDTO;
import com.cupk.aiacademy.dto.PaperResponseDTO;
import com.cupk.aiacademy.installation.PaperVersionMigration;
import com.cupk.aiacademy.mapper.QuestionMapper;
import com.cupk.aiacademy.pojo.Question;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** An enabled paper ID is a version. Only draft rows can be replaced. */
@Component
@RequiredArgsConstructor
@DependsOnDatabaseInitialization
public class PaperVersions {
    public enum Kind {
        EXAM("exam"), HOMEWORK("homework");
        final String prefix;
        Kind(String type) { prefix = "t_" + type; }
        String paper() { return prefix + "_paper"; }
    }
    record Header(int id, int course, int owner, int status, BigDecimal total) {}
    record Link(int id, int questionId, BigDecimal score, int order, boolean required) {}
    record Part(int linkId, int questionId, Long origin, QuestionSnapshot content) {}
    record Version(Long source, String state, String note, List<Part> parts) {}
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final QuestionMapper questions;
    private final QuestionService bank;
    private final PaperHistory history;

    @PostConstruct
    void migrate() throws SQLException {
        try (var connection = Objects.requireNonNull(db.getDataSource()).getConnection()) {
            PaperVersionMigration.apply(connection);
        }
        for (var kind : Kind.values()) {
            var ids = db.queryForList("SELECT p.id FROM " + kind.paper()
                    + " p WHERE p.status IN (1,2) AND NOT EXISTS (SELECT 1 FROM assessment_paper_version v"
                    + " WHERE v.kind=? AND v.paper_id=p.id)", Integer.class, kind.name());
            for (var id : ids) {
                var head = header(kind,id,false);
                var legacy = history.recover(kind,head,links(kind,id));
                insert(kind,head,legacy);
            }
        }
    }

    private Header header(Kind kind, int id, boolean lock) {
        var rows = db.query("SELECT course_id,teacher_id,status,total_score FROM " + kind.paper()
                + " WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (r,n) -> new Header(id,r.getInt(1),r.getInt(2),r.getInt(3),r.getBigDecimal(4)),id);
        if (rows.isEmpty()) throw new BusinessException("找不到该题卷");
        return rows.getFirst();
    }

    private List<Link> links(Kind kind, int id) {
        return db.query("SELECT id,question_id,score,sort_order,COALESCE(required_answer,1) FROM "
                + kind.paper()+"_question WHERE paper_id=? ORDER BY sort_order,id",
                (r,n) -> new Link(r.getInt(1),r.getInt(2),r.getBigDecimal(3),r.getInt(4),r.getBoolean(5)),id);
    }

    private Version read(Kind kind, int id) {
        var result = db.query("SELECT source_paper_id,state,note,body_json FROM assessment_paper_version WHERE kind=? AND paper_id=?",
                (rs,n) -> {
                    try {
                        var parts=json.readValue(rs.getString(4),new TypeReference<List<Part>>() {});
                        if (parts==null || parts.stream().anyMatch(p -> p==null || p.content()==null))
                            return new Version(null,"REVIEW_REQUIRED","历史题卷缺少必要内容",List.of());
                        return new Version(rs.getObject(1,Long.class),rs.getString(2),rs.getString(3),parts);
                    } catch (JsonProcessingException invalid) {
                        return new Version(null,"REVIEW_REQUIRED","历史题卷内容无法核对",List.of());
                    }
                },kind.name(),id);
        return result.isEmpty() ? null : result.getFirst();
    }

    private void insert(Kind kind, Header head, Version value) {
        try {
            db.update("""
                INSERT INTO assessment_paper_version(kind,paper_id,course_id,teacher_id,source_paper_id,state,total_score,body_json,note)
                VALUES(?,?,?,?,?,?,?,?,?)
                """,kind.name(),head.id(),head.course(),head.owner(),value.source(),value.state(),
                    Objects.requireNonNullElse(head.total(),BigDecimal.ZERO),json.writeValueAsString(value.parts()),value.note());
        } catch (JsonProcessingException error) {
            throw new BusinessException("无法保存题卷版本，请重试");
        }
    }

    /** Also used by the Agent's draft question actions before modifying a relation. */
    public void requireEditable(Kind kind, int id) {
        Header head = header(kind,id,true);
        var version = read(kind,id);
        if (head.status()!=0 || (version!=null && !"DRAFT".equals(version.state())) || used(kind,id))
            throw new BusinessException("已启用或已使用的题卷不能修改，请另存新版");
    }

    private boolean used(Kind kind, int id) {
        return !db.queryForList("SELECT id FROM "+kind.prefix+"_session WHERE paper_id=? LIMIT 1",Integer.class,id).isEmpty()
                || !db.queryForList("SELECT a.id FROM "+kind.prefix+"_answer a JOIN "+kind.paper()
                    +"_question i ON i.id=a.paper_question_id WHERE i.paper_id=? LIMIT 1",Integer.class,id).isEmpty();
    }

    void deleteDraft(Kind kind, int id) {
        requireEditable(kind,id);
        db.update("DELETE FROM assessment_paper_version WHERE kind=? AND paper_id=? AND state='DRAFT'",kind.name(),id);
    }

    /** Only server-resolved frozen source questions may be retained in a new version. */
    QuestionSnapshot inherited(Kind kind, PaperRequestDTO request, PaperRequestDTO.PaperQuestionRequest item) {
        if (item.getSourcePaperQuestionId()==null) return null;
        var owner = db.queryForList("SELECT p.id FROM "+kind.paper()+" p JOIN "+kind.paper()
                +"_question i ON i.paper_id=p.id WHERE i.id=? AND i.question_id=? AND p.course_id=? AND p.teacher_id=?",
                Integer.class,item.getSourcePaperQuestionId(),item.getQuestionId(),request.getCourseId(),request.getTeacherId());
        if (owner.isEmpty()) throw new BusinessException("原题版本与课程或教师不符");
        return frozen(kind,owner.getFirst()).stream()
                .filter(p -> p.linkId()==item.getSourcePaperQuestionId() && p.questionId()==item.getQuestionId())
                .map(Part::content).findFirst().orElseThrow(() -> new BusinessException("找不到对应的原卷题目"));
    }

    /** Called after the paper and links have been written, in the same transaction. */
    void save(Kind kind, int id, PaperRequestDTO input) {
        Header head = header(kind,id,true);
        Version previous = read(kind,id);
        if (previous!=null && !"DRAFT".equals(previous.state())) throw new BusinessException("已启用的卷面不可覆盖");
        Long source = previous==null ? null : previous.source();
        if (input!=null && input.getSourcePaperId()!=null) source=input.getSourcePaperId();
        if (source!=null) {
            var original=header(kind,Math.toIntExact(source),false);
            if (head.course()!=original.course() || head.owner()!=original.owner())
                throw new BusinessException("新版须保留来源卷所属的课程和教师");
        }
        Map<Integer,Part> retained = new HashMap<>();
        if (input==null && previous!=null) {
            previous.parts().forEach(p -> retained.put(p.linkId(),p));
        }
        var items = input==null ? Map.<Integer,PaperRequestDTO.PaperQuestionRequest>of() : input.getQuestions().stream()
                .collect(Collectors.toMap(PaperRequestDTO.PaperQuestionRequest::getSortOrder,Function.identity()));
        List<Link> links = links(kind,id);
        if (links.isEmpty()) throw new BusinessException("不能启用空卷");
        boolean draft = head.status()==0;
        var selected = new ArrayList<Part>();
        if (input!=null) {
            for (var link : links) {
                var item = items.get(link.order());
                var original = inherited(kind,input,item);
                if (original!=null)
                    retained.put(link.id(), new Part(link.id(),link.questionId(),item.getSourcePaperQuestionId(),original));
            }
        }
        var ids = links.stream().filter(i -> !retained.containsKey(i.id())).map(Link::questionId).distinct().sorted().toList();
        Map<Integer,Question> live = new HashMap<>();
        if (!draft && !ids.isEmpty()) {
            questions.selectList(new QueryWrapper<Question>().in("id",ids).orderByAsc("id").last("FOR UPDATE"))
                    .forEach(q -> live.put(q.getId(),q));
        }
        for (var link : links) {
            var existing = retained.get(link.id());
            if (existing!=null) {
                if (existing.questionId()!=link.questionId()) throw new BusinessException("题卷引用已发生变化");
                selected.add(new Part(link.id(),link.questionId(),existing.origin(),
                        existing.content().arranged(link.score(),link.order(),link.required())));
            } else if (!draft) {
                var q = live.get(link.questionId());
                if (q==null || !Objects.equals(q.getStatus(),1) || !Objects.equals(q.getCourseId(),head.course())
                        || !Objects.equals(q.getTeacherId(),head.owner()))
                    throw new BusinessException("题目已停用、缺失或不属于当前课程，请重新选题");
                selected.add(new Part(link.id(),q.getId(),null,QuestionSnapshot.capture(bank,q,link.score(),link.order(),link.required())));
            }
        }
        if (!draft && !complete(head,links,selected)) throw new BusinessException("卷面题目、答案或总分不完整，无法启用");
        if (previous!=null)
            db.update("DELETE FROM assessment_paper_version WHERE kind=? AND paper_id=? AND state='DRAFT'",kind.name(),id);
        if (!draft || source!=null || !selected.isEmpty())
            insert(kind,head,new Version(source,draft?"DRAFT":"FROZEN",null,selected));
    }

    static boolean complete(Header head, List<Link> links, List<Part> parts) {
        if (head.total()==null || parts==null || parts.isEmpty() || parts.size()!=links.size()) return false;
        BigDecimal sum = BigDecimal.ZERO;
        var seen = new HashSet<Integer>();
        for (int i=0;i<links.size();i++) {
            var link = links.get(i);
            var p = parts.get(i);
            var q = p.content();
            if (p.linkId()!=link.id() || p.questionId()!=link.questionId() || link.order()<1 || !seen.add(link.order())
                    || link.score()==null || link.score().signum()<=0 || q==null || q.maxScore()==null
                    || q.maxScore().compareTo(link.score())!=0 || !Objects.equals(q.sortOrder(),link.order())
                    || q.requiredAnswer()!=link.required() || q.questionType()==null || q.stem()==null || q.stem().isBlank()
                    || q.options()==null || q.correctAnswers()==null || q.correctAnswers().stream().anyMatch(Objects::isNull)
                    || (q.correctAnswers().isEmpty() && q.questionType()!=QuestionType.FILE_UPLOAD)) return false;
            sum=sum.add(q.maxScore());
        }
        return sum.compareTo(head.total())==0;
    }

    List<Part> frozen(Kind kind, int id) {
        var head=header(kind,id,false);
        var version=read(kind,id);
        if (version==null || !"FROZEN".equals(version.state()) || !complete(head,links(kind,id),version.parts()))
            throw new BusinessException("旧卷缺少可核对的完整题面，请核对原卷后另建题卷");
        return version.parts();
    }

    public void requirePublished(Kind kind, int id) {
        if (header(kind,id,true).status()!=1) throw new BusinessException("请选用已启用的题卷");
        frozen(kind,id);
    }

    QuestionSnapshot historical(Kind kind, Integer linkId, Integer questionId) {
        if (linkId==null) throw new BusinessException("历史答卷缺少题目快照，无法核对原题");
        var rows=db.queryForList("SELECT paper_id FROM "+kind.paper()+"_question WHERE id=?",Integer.class,linkId);
        if (rows.isEmpty()) throw new BusinessException("历史答卷缺少题目快照，无法核对原题");
        return frozen(kind,rows.getFirst()).stream().filter(p -> p.linkId()==linkId && Objects.equals(p.questionId(),questionId))
                .findFirst().orElseThrow(() -> new BusinessException("无法核对原卷题目")).content();
    }

    void describe(Kind kind, PaperResponseDTO dto) {
        int id = dto.getId().intValue();
        var version = read(kind,id);
        boolean draft = dto.getStatus()==PaperStatus.DRAFT;
        List<Link> links=links(kind,id);
        if (version!=null) dto.setSourcePaperId(version.source());
        if (!draft && (version==null || !"FROZEN".equals(version.state())
                || !complete(header(kind,id,false),links,version.parts()))) {
            dto.setSnapshotStatus("REVIEW_REQUIRED");
            dto.setSnapshotMessage(version!=null && version.note()!=null ? version.note() : "缺少完整原卷证据，请核对后另建题卷");
            dto.setPaperQuestions(List.of());
            return;
        }
        dto.setSnapshotStatus(draft?"DRAFT":"FROZEN");
        var parts = new HashMap<Integer,Part>();
        if (version!=null) version.parts().forEach(p -> parts.put(p.linkId(),p));
        dto.setPaperQuestions(links.stream().map(link -> {
            var item = new PaperResponseDTO.PaperQuestionResponse();
            item.setId((long)link.id());
            item.setQuestionId((long)link.questionId());
            item.setSortOrder(link.order());
            item.setScore(link.score());
            item.setRequiredAnswer(link.required());
            var part = parts.get(link.id());
            if (part!=null) {
                item.setSourcePaperQuestionId(part.origin());
                item.setQuestionContent(part.content().stem());
                item.setQuestionType(part.content().questionType());
            } else {
                var q=questions.selectById(link.questionId());
                item.setQuestionContent(q==null ? "原题已删除，请重新选题" : q.getTitle());
                if (q!=null) item.setQuestionType(QuestionType.fromStorageValue(q.getQuestionType()));
            }
            return item;
        }).toList());
    }

    PaperRequestDTO copy(PaperResponseDTO dto) {
        if ("REVIEW_REQUIRED".equals(dto.getSnapshotStatus())) throw new BusinessException("请先核对历史题卷");
        var request=new PaperRequestDTO();
        request.setSourcePaperId(dto.getId());
        request.setCourseId(dto.getCourseId());
        request.setTeacherId(dto.getTeacherId());
        request.setDurationMinutes(dto.getDurationMinutes());
        var title=dto.getName();
        request.setName(title.substring(0,Math.min(title.length(),94))+" · 新版");
        request.setDescription(dto.getDescription());
        request.setStatus(PaperStatus.DRAFT);
        request.setIgnoreWarnings(true);
        request.setQuestions(dto.getPaperQuestions().stream().map(item -> {
            var link=new PaperRequestDTO.PaperQuestionRequest();
            link.setQuestionId(item.getQuestionId());
            link.setSourcePaperQuestionId("FROZEN".equals(dto.getSnapshotStatus()) ? item.getId() : item.getSourcePaperQuestionId());
            link.setScore(item.getScore());
            link.setRequiredAnswer(item.getRequiredAnswer());
            link.setSortOrder(item.getSortOrder());
            return link;
        }).toList());
        return request;
    }
}
