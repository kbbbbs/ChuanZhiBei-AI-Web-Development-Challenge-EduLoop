package com.cupk.aiacademy.dto.imports;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

/** Assessment sessions use reusable homework papers, unlike the legacy assignment table. */
@Data
public class HomeworkSessionExportRow {
    @ExcelProperty("作业名称")
    private String name;
    @ExcelProperty("教学班ID")
    private String classId;
    @ExcelProperty("作业卷ID")
    private String paperId;
    @ExcelProperty("作业卷名称")
    private String paperName;
    @ExcelProperty("开放时间")
    private String startTime;
    @ExcelProperty("截止时间")
    private String endTime;
    @ExcelProperty("状态")
    private String status;
    @ExcelProperty("说明")
    private String description;
}
