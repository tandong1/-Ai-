package com.study.vo;

import lombok.Data;

import java.util.List;

@Data
public class PointsRecordsVO {
    private Integer currentBalance;
    private List<PointsRecordVO> list;
    private Long total;
    private Integer page;
    private Integer pageSize;
    private Boolean hasMore;
}
