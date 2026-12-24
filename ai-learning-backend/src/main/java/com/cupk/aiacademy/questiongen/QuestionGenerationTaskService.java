package com.cupk.aiacademy.questiongen;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.dto.GenerateQuestionsFromKbRequest;
import com.cupk.aiacademy.dto.QuestionRequestDTO;
import com.cupk.aiacademy.rag.NativeRagService;
import com.cupk.aiacademy.rag.RagAccessException;
import com.cupk.aiacademy.service.PermissionService;
import com.cupk.aiacademy.service.QuestionService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.Executor;

/**
 * Knowledge-base question generation as a background task with a stored draft.
 *
 * Questions are generated in small batches and appended to the draft as each batch finishes, so a failure or restart
 * keeps what was made and a resume asks only for the remainder. Saving to the question bank marks each draft question,
 * so saving again never writes the same question twice.
 */
@Service
public class QuestionGenerationTaskService {
    private static final int BATCH = 5;
    private final JdbcTemplate db;
    private final QuestionService questions;
    private final PermissionService permissions;
    private final NativeRagService rag;
    private final ObjectMapper json;
    private final GenerationQuestionDrafts codec;
    private final TransactionTemplate transactions;
    private final Executor executor;

    public QuestionGenerationTaskService(JdbcTemplate db, QuestionService questions, PermissionService permissions,
                                         NativeRagService rag, ObjectMapper json,
                                         @Qualifier("preparationTaskExecutor") Executor executor,
                                         PlatformTransactionManager manager, Validator validator) {
        this.db = db;
        this.questions = questions;
        this.permissions = permissions;
        this.rag = rag;
        this.json = json;
        this.codec = new GenerationQuestionDrafts(json, validator);
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.executor = executor;
    }

    @PostConstruct
    public void initialize() {
        db.execute("CREATE TABLE IF NOT EXISTS t_question_generation_task (id VARCHAR(36) PRIMARY KEY, actor_id INT NOT NULL, "
                + "teacher_id BIGINT NOT NULL, kb_id VARCHAR(36) NOT NULL, course_id BIGINT NOT NULL, request_json TEXT NOT NULL, "
                + "status VARCHAR(16) NOT NULL, requested INT NOT NULL, questions_json MEDIUMTEXT NOT NULL, error_message VARCHAR(1000), "
                + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        db.update("UPDATE t_question_generation_task SET status='INCOMPLETE', error_message='服务重启导致生成中断，可以继续补生成' WHERE status='RUNNING'");
    }

    public Map<String, Object> start(GenerateQuestionsFromKbRequest request) {
        permissions.requireTeacherOrAdmin();
        if (request == null || request.getKnowledgeBaseId() == null || request.getKnowledgeBaseId().isBlank()) throw new BusinessException("知识库不能为空");
        if (request.getCourseId() == null) throw new BusinessException("请选择课程");
        AuthUtils.LoginUser user = permissions.currentUser();
        long teacherId = authorize(request.getCourseId(), request.getKnowledgeBaseId(), user);
        int count = request.getCount() == null || request.getCount() < 1 ? 5 : Math.min(20, request.getCount());
        request.setCount(count);
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO t_question_generation_task(id,actor_id,teacher_id,kb_id,course_id,request_json,status,requested,questions_json) VALUES(?,?,?,?,?,?,'RUNNING',?,'[]')",
                id, user.getUserId(), teacherId, request.getKnowledgeBaseId(), request.getCourseId(), write(request), count);
        submit(id);
        return view(row(id));
    }

    public Map<String, Object> get(String id) { return view(owned(id)); }

    /** The current teacher's recent tasks for one knowledge base, newest first. */
    public List<Map<String, Object>> list(String knowledgeBaseId) {
        return list(knowledgeBaseId, null);
    }

    public List<Map<String, Object>> list(String knowledgeBaseId, Long courseId) {
        permissions.requireTeacherOrAdmin();
        var actor = permissions.currentUser();
        String filter = " WHERE actor_id=? AND kb_id=? AND status<>'DISCARDED'";
        List<Object> params = new ArrayList<>(List.of(actor.getUserId(), knowledgeBaseId));
        if (courseId != null) {
            filter += " AND course_id=?";
            params.add(courseId);
        }
        var rows = db.queryForList("SELECT * FROM t_question_generation_task" + filter
                + " ORDER BY created_at DESC, id DESC LIMIT 20", params.toArray());
        var verified = new HashMap<Long, Long>();
        return rows.stream().filter(task -> {
            long course = ((Number) task.get("course_id")).longValue();
            long teacher = verified.computeIfAbsent(course, key -> authorize(key, knowledgeBaseId, actor));
            return teacher == ((Number) task.get("teacher_id")).longValue();
        }).map(this::view).toList();
    }

    public Map<String, Object> resume(String id) {
        var task = owned(id);
        if (!"INCOMPLETE".equals(task.get("status"))) throw new BusinessException("只有未完成的任务可以继续生成");
        if (db.update("UPDATE t_question_generation_task SET status='RUNNING',error_message=NULL,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='INCOMPLETE'", id) != 1)
            throw new BusinessException("任务状态已变化，请刷新后重试");
        submit(id);
        return view(row(id));
    }

    /** Every supplied id must still exist in this task. Never trust client-issued receipts. */
    public Map<String, Object> updateDrafts(String id, List<Map<String, Object>> edited) {
        if (edited == null) throw new BusinessException("题目列表不能为空");
        return transactions.execute(tx -> {
            var task = locked(id);
            var stored = new LinkedHashMap<String, Map<String,Object>>();
            for (var draft : drafts(task)) stored.put((String) draft.get("draftId"), draft);
            List<Map<String,Object>> next = new ArrayList<>();
            for (var item : edited) {
                var before = item == null ? null : stored.remove(item.get("draftId"));
                if (before == null) throw new BusinessException("题目标识无效或重复，请重新打开任务");
                next.add(GenerationQuestionDrafts.edit(before,item));
            }
            for (var omitted : stored.values())
                if (Boolean.TRUE.equals(omitted.get("saved"))) next.add(omitted);
            persist(task, next);
            return view(row(id));
        });
    }

    public Map<String, Object> save(String id) {
        return saveSelected(id, null);
    }

    public Map<String, Object> save(String id, List<String> draftIds) {
        if (draftIds == null || draftIds.isEmpty() || draftIds.stream().anyMatch(key -> key == null || key.isBlank()))
            throw new BusinessException("请选择要入库的题目");
        return saveSelected(id, new LinkedHashSet<>(draftIds));
    }

    private Map<String, Object> saveSelected(String id, Set<String> selected) {
        var task = owned(id);
        requireEditable(task);
        var targets = drafts(task);
        if (selected != null) {
            targets.removeIf(q -> !selected.contains(q.get("draftId")));
            if (targets.size() != selected.size()) throw new BusinessException("所选题目已变化，请重新打开任务");
        }
        int savedNow = 0, failedNow = 0;
        for (var initial : targets) {
            if (Boolean.TRUE.equals(initial.get("saved"))) continue;
            try {
                if (Boolean.TRUE.equals(transactions.execute(tx -> saveOne(id, initial)))) savedNow++;
            } catch (ForbiddenException | RagAccessException denied) {
                throw denied;
            } catch (RuntimeException error) {
                // QuestionService joins this transaction. After rollback, record a failure separately
                // only if another tab has not already saved or changed this draft.
                String message = error instanceof BusinessException && error.getMessage() != null
                        ? error.getMessage() : "本题保存失败，请核对内容后重试";
                transactions.executeWithoutResult(tx -> recordFailure(id, initial, message));
                failedNow++;
            }
        }
        var result = view(owned(id));
        result.put("savedNow", savedNow);
        result.put("failedNow", failedNow);
        return result;
    }

    private boolean saveOne(String id, Map<String,Object> initial) {
        var task = locked(id);
        var drafts = drafts(task);
        var draft = find(drafts,initial);
        if (Boolean.TRUE.equals(draft.get("saved"))) return false;
        if (!draft.equals(initial)) throw new BusinessException("题目已变化，请重新核对后入库");
        var created = questions.create(codec.forBank(draft,task));
        if (created == null || created.getId() == null || created.getId() <= 0)
            throw new BusinessException("未读取到题库编号，请重试");
        draft.put("saved", true);
        draft.put("savedId", created.getId());
        draft.remove("saveError");
        persist(task, drafts);
        return true;
    }

    private void recordFailure(String id, Map<String,Object> initial, String error) {
        var task = locked(id);
        var drafts = drafts(task);
        var draft = find(drafts,initial);
        if (Boolean.TRUE.equals(draft.get("saved"))) return;
        if (!draft.equals(initial)) throw new BusinessException("题目已变化，请重新核对后入库");
        draft.put("saveError", error);
        persist(task, drafts);
    }

    private Map<String,Object> find(List<Map<String,Object>> drafts, Map<String,Object> original) {
        return drafts.stream().filter(q -> Objects.equals(q.get("draftId"),original.get("draftId"))).findFirst()
                .orElseThrow(() -> new BusinessException("题目已移除，请刷新任务"));
    }

    private void persist(Map<String,Object> task, List<Map<String,Object>> drafts) {
        String status = task.get("status").toString();
        if (!"INCOMPLETE".equals(status)) {
            if (drafts.isEmpty()) status = "DISCARDED";
            else if (drafts.stream().allMatch(q -> Boolean.TRUE.equals(q.get("saved")))) status = "SAVED";
        }
        if (db.update("UPDATE t_question_generation_task SET questions_json=?,status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                write(drafts), status, task.get("id")) != 1) throw new BusinessException("草稿状态已变化");
    }

    public Map<String, Object> discard(String id) {
        owned(id);
        db.update("UPDATE t_question_generation_task SET status='DISCARDED',updated_at=CURRENT_TIMESTAMP WHERE id=?", id);
        return view(row(id));
    }

    private void submit(String id) {
        try { executor.execute(() -> run(id)); }
        catch (RuntimeException busy) {
            finish(id, "INCOMPLETE", "生成任务队列暂时繁忙，可以稍后继续生成");
            throw new BusinessException("生成任务队列暂时繁忙，请稍后重试");
        }
    }

    private void run(String id) {
        try {
            var task = row(id);
            // The persisted requester is re-validated; a disabled account or lost course stops the task.
            UserContext.set(permissions.resolveActiveUser(((Number) task.get("actor_id")).intValue()));
            var request = json.readValue(task.get("request_json").toString(), GenerateQuestionsFromKbRequest.class);
            long teacherId = ((Number) task.get("teacher_id")).longValue();
            int requested = ((Number) task.get("requested")).intValue();
            while (true) {
                var current = owned(id);
                if (!"RUNNING".equals(current.get("status"))) return;
                List<Map<String, Object>> drafts = drafts(current);
                int missing = requested - drafts.size();
                if (missing <= 0) break;
                request.setCount(Math.min(BATCH, missing));
                List<QuestionRequestDTO> generated = questions.generateFromKnowledgeBase(request, teacherId);
                Set<String> known = new HashSet<>();
                drafts.forEach(draft -> known.add(String.valueOf(draft.get("content")).trim()));
                int added = 0;
                for (QuestionRequestDTO question : generated == null ? List.<QuestionRequestDTO>of() : generated) {
                    if (drafts.size() >= requested || question.getContent() == null || !known.add(question.getContent().trim())) continue;
                    Map<String, Object> draft = json.convertValue(question, new TypeReference<>() {});
                    GenerationQuestionDrafts.separateReference(draft);
                    draft.put("draftId", UUID.randomUUID().toString());
                    drafts.add(draft);
                    added++;
                }
                if (added == 0) throw new BusinessException("资料中没有更多可出的不重复题目");
                db.update("UPDATE t_question_generation_task SET questions_json=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='RUNNING'", write(drafts), id);
            }
            finish(id, "READY", null);
        } catch (Exception error) {
            finish(id, "INCOMPLETE", error instanceof BusinessException || error instanceof RagAccessException || error instanceof ForbiddenException
                    ? error.getMessage() : "生成过程失败，请检查资料和模型配置后继续生成");
        } finally {
            UserContext.clear();
        }
    }

    private void finish(String id, String status, String error) {
        db.update("UPDATE t_question_generation_task SET status=?,error_message=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='RUNNING'",
                status, error == null ? null : error.substring(0, Math.min(error.length(), 1000)), id);
    }

    private long authorize(long courseId, String kb, AuthUtils.LoginUser actor) {
        if (courseId <= 0 || courseId > Integer.MAX_VALUE) throw new BusinessException("课程编号无效");
        var course = permissions.getCourse((int) courseId);
        permissions.requireCourseTeacher(course);
        Integer teacher = course.getTeacherId();
        if (teacher == null || ("teacher".equals(actor.getRoleCode()) && !teacher.equals(actor.getUserId())))
            throw new ForbiddenException("课程归属已变化，请重新核对");
        rag.requireReadableBaseIdsForOwner(List.of(kb), actor.getUserId());
        // A teacher may have several libraries. A course-bound library must match this course,
        // while the original standalone private-library workflow remains supported.
        Integer sources = db.queryForObject("""
                SELECT COUNT(*)
                FROM native_rag_base b LEFT JOIN course_knowledge_base k ON k.kb_id=b.id
                WHERE b.id=? AND b.owner_id=?
                  AND (k.course_id IS NULL OR (k.course_id=? AND k.archived=FALSE))
                """, Integer.class, kb, actor.getUserId(), courseId);
        if (!Integer.valueOf(1).equals(sources))
            throw new ForbiddenException("资料归属已变化、课程与知识库不匹配或资料已归档");
        return teacher;
    }

    private Map<String,Object> owned(String id) { return checked(row(id)); }

    private Map<String,Object> locked(String id) {
        var task = checked(row(id, true));
        requireEditable(task);
        return task;
    }

    private void requireEditable(Map<String,Object> task) {
        if ("RUNNING".equals(task.get("status"))) throw new BusinessException("题目仍在生成，完成后再编辑或保存");
    }

    private Map<String,Object> checked(Map<String,Object> task) {
        permissions.requireTeacherOrAdmin();
        var actor = permissions.currentUser();
        if (!Objects.equals(((Number) task.get("actor_id")).intValue(), actor.getUserId()))
            throw new ForbiddenException("只能查看自己发起的出题任务");
        if ("DISCARDED".equals(task.get("status"))) throw new BusinessException("出题任务已放弃");
        long teacher = authorize(((Number)task.get("course_id")).longValue(), task.get("kb_id").toString(), actor);
        if (teacher != ((Number)task.get("teacher_id")).longValue()) throw new ForbiddenException("课程归属已变化");
        return task;
    }

    private Map<String,Object> row(String id) { return row(id, false); }

    private Map<String, Object> row(String id, boolean lock) {
        var rows = db.queryForList("SELECT * FROM t_question_generation_task WHERE id=?" + (lock ? " FOR UPDATE" : ""), id);
        if (rows.isEmpty()) throw new BusinessException("出题任务不存在");
        return rows.getFirst();
    }

    private List<Map<String, Object>> drafts(Map<String, Object> task) {
        try {
            List<Map<String,Object>> drafts = json.readValue(task.get("questions_json").toString(), new TypeReference<>() {});
            drafts.forEach(GenerationQuestionDrafts::separateReference);
            return drafts;
        }
        catch (Exception unreadable) { throw new BusinessException("出题草稿无法读取"); }
    }

    private Map<String, Object> view(Map<String, Object> task) {
        List<Map<String, Object>> drafts = drafts(task);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", task.get("id"));
        view.put("knowledgeBaseId", task.get("kb_id"));
        view.put("courseId", task.get("course_id"));
        view.put("status", task.get("status"));
        view.put("requested", task.get("requested"));
        view.put("generated", drafts.size());
        view.put("saved", (int) drafts.stream().filter(draft -> Boolean.TRUE.equals(draft.get("saved"))).count());
        view.put("errorMessage", task.get("error_message"));
        view.put("createdAt", task.get("created_at"));
        view.put("updatedAt", task.get("updated_at"));
        view.put("questions", drafts);
        return view;
    }

    private String write(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception error) { throw new IllegalStateException("出题任务无法保存"); }
    }
}
