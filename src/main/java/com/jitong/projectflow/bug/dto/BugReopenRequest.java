package com.jitong.projectflow.bug.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class BugReopenRequest {
    @Schema(description = "重新激活时指定的处理人；不填则保留当前处理人。")
    private Long assigneeId;

    @Schema(description = "重新激活原因。")
    private String reason;
}
