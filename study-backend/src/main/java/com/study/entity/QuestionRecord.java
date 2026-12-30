package com.study.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.study.handler.QuestionImageListTypeHandler;
import lombok.Data;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 答题记录实体
 */
@Data
@TableName(value = "question_records", autoResultMap = true)
public class QuestionRecord implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long questionId;

    private String subject;

    private String userAnswer;

    private Boolean isCorrect;

    private String correctAnswer;

    private String analysis;

    @TableField(typeHandler = QuestionImageListTypeHandler.class)
    private List<QuestionImage> questionImages;

    @TableField(typeHandler = QuestionImageListTypeHandler.class)
    private List<QuestionImage> analysisImages;

    private Integer attemptCount;

    private Boolean firstAttemptCorrect;

    private Integer timeSpent;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime answeredAt;
}
