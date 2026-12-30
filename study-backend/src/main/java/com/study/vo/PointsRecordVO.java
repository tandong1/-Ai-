package com.study.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class PointsRecordVO {
    private Long id;
    private String changeType;
    private Integer changeAmount;
    private String sourceType;
    private String description;
    private Integer balanceAfter;
    private LocalDateTime createdAt;
}
