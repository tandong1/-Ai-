package com.study.vo;

import lombok.Data;

import java.time.LocalDate;

@Data
public class RecentQuestionVO {
    private Long id;
    private Long userId;
    private String subject;
    private String questionText;
    private LocalDate generatedDate;
    private Boolean mediaLocked;
}
