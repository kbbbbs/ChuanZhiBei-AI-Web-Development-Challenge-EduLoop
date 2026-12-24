package com.cupk.aiacademy.workbench;

import com.cupk.aiacademy.common.UserContext;
import com.cupk.aiacademy.learning.r19.R19DraftEditor;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

@Service
public class TeacherWorkItems {
    private static final Logger log = LoggerFactory.getLogger(TeacherWorkItems.class);
    private static final List<String> BUCKETS = List.of("TODO","PROCESSING","UPCOMING");
    private final NamedParameterJdbcTemplate db;
    private final ObjectMapper json;
    private final R19DraftEditor editor;

    public TeacherWorkItems(JdbcTemplate db, ObjectMapper json, R19DraftEditor editor) {
        this.db = new NamedParameterJdbcTemplate(db);
        this.json = json;
        this.editor = editor;
    }

    static class Invalid extends RuntimeException {
        final String code;
        Invalid(String code, String msg) { super(msg); this.code = code; }
    }

    public record Page(List<Item> items, String nextCursor, Map<String,Long> counts, Map<String,Long> totals,
                       List<String> partialSources, @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime asOf) {}

    public record Item(String key, String kind, String objectId, Integer courseId, String courseTitle,
                       Integer classId, String className, String bucket, String title, String reason,
                       @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime updatedAt,
                       Map<String,Object> target, Integer progress, long count,
                       @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime startTime,
                       @JsonFormat(shape=JsonFormat.Shape.STRING) LocalDateTime endTime) {
        LocalDateTime orderingTime() {
            return "UPCOMING".equals(bucket) ? startTime : updatedAt;
        }
    }

    @Transactional(readOnly=true)
    public Page list(Integer courseId, Integer classId, String bucket, String cursor, int size) {
        Integer owner = UserContext.getCurrentUserId();
        if (owner == null) throw new Invalid("401","请先登录");
        if (!"teacher".equals(UserContext.getCurrentRoleCode())) throw new Invalid("403","仅任课教师可查看教学任务");
        if (!BUCKETS.contains(bucket) || size < 1 || size > 50) throw new Invalid("400","任务分类或每页数量无效");
        var scope = owner + "/" + courseId + "/" + classId + "/" + bucket;
        var after = cursor == null || cursor.isBlank() ? null : Position.parse(scope, cursor);
        var courses = new HashMap<Integer,String>();
        var params = new HashMap<String,Object>();
        params.put("owner",owner);
        params.put("course",courseId);
        params.put("classId",classId);
        db.query("SELECT id,title FROM t_course WHERE teacher_id=:owner" + (courseId==null ? "" : " AND id=:course"),
                params, rs -> { courses.put(rs.getInt("id"),rs.getString("title")); });
        if (classId!=null) {
            var selected = db.queryForList("SELECT course_id FROM t_teaching_class WHERE teacher_id=:owner AND id=:classId AND course_id IS NOT NULL",
                    params,Integer.class).stream().findFirst().orElse(null);
            if (selected==null || !courses.containsKey(selected)) throw new Invalid("403","所选教学班不可用");
            courses.keySet().retainAll(Set.of(selected));
        } else if (courseId!=null && !courses.containsKey(courseId)) throw new Invalid("403","所选课程不可用");

        var feed = new Feed(courses, params, courseId==null && classId==null);
        var sources = new WorkItemSources(db, json, feed);
        if (!courses.isEmpty()) {
            feed.read("DOCUMENT",sources::documents,"TODO","PROCESSING");
            feed.read("QUESTION_TASK",sources::questions,"TODO","PROCESSING");
        }
        if (feed.all || !courses.isEmpty()) {
            feed.read("PREPARATION",new PreparationItems(db,json,editor,feed)::read,"TODO","PROCESSING");
            for (var kind : List.of("EXAM","HOMEWORK")) {
                feed.read(kind+"_DRAFT",()->sources.drafts(kind),"TODO");
                if (!courses.isEmpty()) {
                    feed.read(kind+"_GRADING",()->sources.grading(kind),"TODO");
                    feed.read(kind+"_SESSION",()->sources.sessions(kind),"UPCOMING");
                }
            }
        }
        return feed.page(scope,bucket,after,size);
    }

    // The cursor is a sorting boundary, never an authorization token or a SQL fragment.
    private record Position(LocalDateTime time,String key) {
        static Position parse(String scope,String encoded) {
            try {
                if (encoded.length()>1024) throw new IllegalArgumentException();
                String raw = new String(Base64.getUrlDecoder().decode(encoded),StandardCharsets.UTF_8);
                String[] parts = raw.split("\n",3);
                if (parts.length!=3 || !scope.equals(parts[0]) || parts[2].isBlank()) throw new IllegalArgumentException();
                return new Position(LocalDateTime.parse(parts[1]),parts[2]);
            } catch (IllegalArgumentException | DateTimeParseException bad) {
                throw new Invalid("400","分页位置无效，请从第一页重新查看");
            }
        }

        static String encode(String scope, Item last) {
            String raw = scope + "\n" + last.orderingTime() + "\n" + last.key();
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }
    }

    static JsonNode tree(ObjectMapper mapper, String value) {
        try { return mapper.readTree(value==null ? "null" : value); }
        catch (JsonProcessingException e) { throw new Unreadable(); }
    }
    static class Unreadable extends RuntimeException {}

    /** Per request only. Unknown totals must never look like zero completed tasks. */
    static final class Feed {
        final Map<Integer,String> courses;
        final Map<String,Object> params;
        final boolean all;
        final LocalDateTime now=LocalDateTime.now();
        private final Map<String,Item> byKey=new LinkedHashMap<>();
        private final List<String> failures=new ArrayList<>();
        private final Set<String> affected=new HashSet<>();

        Feed(Map<Integer,String> courses, Map<String,Object> params, boolean all) {
            this.courses=courses;
            this.params=params;
            this.all=all;
            params.put("courses",courses.keySet());
            params.put("now",now);
        }

        void read(String kind, Runnable source, String... buckets) {
            try { source.run(); }
            catch (DataAccessException | Unreadable e) {
                log.warn("Work-item source {} not available ({})",kind,e.getClass().getSimpleName());
                unavailable(kind,buckets);
            }
        }

        void unavailable(String kind,String... buckets) {
            if (!failures.contains(kind)) failures.add(kind);
            Collections.addAll(affected,buckets);
        }

        void add(String kind, Object id, Integer courseId, Integer classId, String className,
                 String bucket, String title, String reason, LocalDateTime updatedAt, Map<String,Object> target,
                 Integer progress, long count, LocalDateTime start, LocalDateTime end) {
            if (courseId==null ? !all : !courses.containsKey(courseId)) return;
            if (classId!=null && params.get("classId")!=null && !classId.equals(params.get("classId"))) return;
            String key = kind+":"+id;
            byKey.put(key,new Item(key,kind,id.toString(),courseId,courses.get(courseId),classId,className,bucket,
                    title,reason,updatedAt==null?LocalDateTime.of(1970,1,1,0,0):updatedAt,Map.copyOf(target),
                    progress==null?null:Math.clamp(progress,0,100),count,start,end));
        }

        private Page page(String scope,String bucket,Position after,int size) {
            var totals = new LinkedHashMap<String,Long>();
            var counts = new LinkedHashMap<String,Long>();
            BUCKETS.forEach(b->{totals.put(b,0L); counts.put(b,0L);});
            Comparator<LocalDateTime> order = "UPCOMING".equals(bucket) ? Comparator.naturalOrder() : Comparator.reverseOrder();
            var rows = new ArrayList<Item>();
            for (var item : byKey.values()) {
                totals.merge(item.bucket(),1L,Long::sum);
                counts.merge(item.bucket(),item.count(),Long::sum);
                if (!item.bucket().equals(bucket)) continue;
                if (after!=null) {
                    int delta = order.compare(item.orderingTime(),after.time());
                    if (delta<0 || delta==0 && item.key().compareTo(after.key())<=0) continue;
                }
                rows.add(item);
            }
            affected.forEach(b->{totals.put(b,null); counts.put(b,null);});
            rows.sort(Comparator.comparing(Item::orderingTime,order).thenComparing(Item::key));
            String next = rows.size()>size ? Position.encode(scope,rows.get(size-1)) : null;
            return new Page(List.copyOf(rows.subList(0,Math.min(rows.size(),size))),next,counts,totals,failures,now);
        }
    }
}
