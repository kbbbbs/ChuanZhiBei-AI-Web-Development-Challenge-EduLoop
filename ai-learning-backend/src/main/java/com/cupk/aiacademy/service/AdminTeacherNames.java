package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.UserContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Enrich already authorized list rows. Never fetch a user directory or use a course label as identity. */
@Service
public class AdminTeacherNames {
    private final NamedParameterJdbcTemplate db;

    public AdminTeacherNames(JdbcTemplate jdbc) {
        this.db = new NamedParameterJdbcTemplate(jdbc);
    }

    public <T> void attach(Collection<T> rows, Function<T, Number> owner, BiConsumer<T, String> setName) {
        if (!"admin".equals(UserContext.getCurrentRoleCode()) || rows.isEmpty()) return;
        var ids = rows.stream().map(owner).filter(Objects::nonNull)
                .map(Number::longValue).filter(id -> id > 0).distinct().toList();
        if (ids.isEmpty()) return;
        Map<Long, String> names = new HashMap<>();
        for (int start = 0; start < ids.size(); start += 500) {
            db.query("SELECT id,nickname FROM t_user WHERE id IN (:ids)",
                    Map.of("ids", ids.subList(start, Math.min(start + 500, ids.size()))),
                    rs -> {
                        String value = rs.getString("nickname");
                        if (value != null && !value.isBlank()) names.put(rs.getLong("id"),value.trim());
                    });
        }
        for (T row : rows) {
            Number id = owner.apply(row);
            if (id != null) setName.accept(row, names.get(id.longValue()));
        }
    }
}
