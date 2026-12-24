package com.cupk.aiacademy.service;

import com.cupk.aiacademy.common.BusinessException;
import com.cupk.aiacademy.common.ExamStatus;

import java.time.LocalDateTime;

/** Opening is inclusive. Both the session deadline and the personal deadline are exclusive. */
final class SubmissionWindow {
    private SubmissionWindow() {}

    static boolean expired(String kind, Integer status, LocalDateTime opensAt, LocalDateTime closesAt,
                           LocalDateTime startedAt, Integer durationMinutes, boolean reject) {
        LocalDateTime now = LocalDateTime.now();
        if (ExamStatus.fromCode(status) != ExamStatus.PUBLISHED || (opensAt != null && now.isBefore(opensAt))) {
            if (reject) throw new BusinessException(kind + "已结束或尚未开放，无法继续作答或交卷");
            return true;
        }
        if (startedAt == null || durationMinutes == null || durationMinutes <= 0) {
            throw new BusinessException(kind + "计时信息不完整，请联系教师");
        }
        LocalDateTime deadline = startedAt.plusMinutes(durationMinutes);
        if (closesAt != null && closesAt.isBefore(deadline)) deadline = closesAt;
        boolean timeout = !now.isBefore(deadline);
        if (timeout && reject) throw new BusinessException(kind + "时间已截止，无法继续作答。截止时间：" + deadline);
        return timeout;
    }
}
