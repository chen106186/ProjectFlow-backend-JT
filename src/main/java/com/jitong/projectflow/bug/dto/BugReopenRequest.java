package com.jitong.projectflow.bug.dto;

import lombok.Data;

@Data
public class BugReopenRequest {

    /** 可选：重新激活时指派的处理人 */
    private Long assigneeId;

    /** 可选：激活/打回原因 */
    private String reason;
}
