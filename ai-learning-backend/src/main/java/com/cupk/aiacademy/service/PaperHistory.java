package com.cupk.aiacademy.service;

import com.cupk.aiacademy.service.PaperVersions.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Do not guess historical answers from today's editable bank. */
@Component
@RequiredArgsConstructor
class PaperHistory {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    Version recover(Kind kind, Header head, List<Link> links) {
        String table = kind.prefix;
        String fk = kind==Kind.EXAM ? "exam" : "homework";
        var evidence = db.query("""
                SELECT a.paper_question_id,a.question_id,a.question_snapshot
                FROM %1$s_answer a JOIN %1$s_record r ON r.id=a.%2$s_record_id
                JOIN %1$s_session s ON s.id=r.%2$s_session_id WHERE s.paper_id=?
                """.formatted(table,fk), (r,n) -> new Evidence(r.getInt(1),r.getInt(2),r.getString(3)),head.id());
        var answers=new HashMap<Integer,Part>();
        try {
            for (var row:evidence) {
                if (row.snapshot()==null || row.snapshot().isBlank()) continue;
                var q=json.readValue(row.snapshot(), QuestionSnapshot.class);
                var part=new Part(row.link(),row.question(),null,q);
                var previous=answers.putIfAbsent(row.link(),part);
                if (previous!=null && !previous.equals(part))
                    return uncertain(kind,head,"不同答卷记录的题面或评分依据不一致");
            }
        } catch (JsonProcessingException error) {
            return uncertain(kind,head,"历史答卷证据无法读取");
        }
        var parts=new ArrayList<Part>();
        for (var link:links) {
            if (answers.containsKey(link.id())) parts.add(answers.get(link.id()));
        }
        if (parts.size()!=answers.size() || !PaperVersions.complete(head,links,parts))
            return uncertain(kind,head,"缺少完整的历史题面或卷题已变更");
        return new Version(null,"FROZEN","按留存答卷核对",parts);
    }

    private Version uncertain(Kind kind, Header head, String reason) {
        var active = db.queryForList("SELECT id FROM "+kind.prefix+"_session WHERE paper_id=? AND status=1 LIMIT 1",
                Integer.class,head.id());
        return new Version(null,"REVIEW_REQUIRED",reason+(active.isEmpty()?"":"，涉及已发布场次"),List.of());
    }

    private record Evidence(int link,int question,String snapshot) {}
}
