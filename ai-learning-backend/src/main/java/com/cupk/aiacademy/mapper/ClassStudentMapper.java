package com.cupk.aiacademy.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cupk.aiacademy.pojo.ClassStudent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ClassStudentMapper extends BaseMapper<ClassStudent> {
    record RosterRow(Integer id, Integer classId, Integer studentId, java.time.LocalDateTime joinTime,
                     Integer status, String studentName, String username) {}

    @Select("""
        SELECT m.id, m.class_id AS classId, m.student_id AS studentId, m.join_time AS joinTime, m.status,
               COALESCE(NULLIF(u.nickname,''),u.username) AS studentName, u.username
        FROM t_class_student m LEFT JOIN t_user u ON u.id=m.student_id
        WHERE m.class_id=#{classId} ORDER BY m.id DESC
        """)
    java.util.List<RosterRow> roster(Integer classId);

    @Select("SELECT * FROM t_class_student WHERE id=#{id} FOR UPDATE")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    ClassStudent selectForUpdate(Integer id);
}
