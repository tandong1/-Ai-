package com.study.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import java.time.OffsetDateTime;

@Data
public class AnnouncementVO {
    private Long id;
    private String title;
    private String summary;
    private Boolean isPinned;
    private OffsetDateTime publishAt;
    private OffsetDateTime expireAt;
    private OffsetDateTime updatedAt;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String content;
}
