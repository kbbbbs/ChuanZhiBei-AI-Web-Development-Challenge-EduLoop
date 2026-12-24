package com.cupk.aiacademy.teacherapply;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface TeacherApplicationMapper extends BaseMapper<TeacherApplication> {
    // Both the review dialog and the confirmed assistant action must win this
    // transition before creating an account. Never write back stale applicant data.
    @Update("""
            UPDATE t_teacher_application
               SET status = #{status}, reviewer_id = #{reviewerId},
                   review_comment = #{reviewComment}, review_time = #{reviewTime}
             WHERE id = #{id} AND status = 0
            """)
    int decidePending(TeacherApplication application);
}
