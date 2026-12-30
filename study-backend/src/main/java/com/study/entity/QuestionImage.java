package com.study.entity;

import lombok.Data;

/** Immutable OSS object reference stored in question/record JSON columns. */
@Data
public class QuestionImage {
    private String assetId;
    private String objectKey;
    private Integer width;
    private Integer height;
    private Long sizeBytes;
    private String contentType;
    private String alt;
}
