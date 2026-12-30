package com.study.vo;

import lombok.Data;

@Data
public class QuestionImageVO {
    private String assetId;
    private String url;
    private Integer width;
    private Integer height;
    private String alt;
}
