package com.study.handler;

import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.study.entity.QuestionImage;

import java.util.List;

/** Keeps the element type when MyBatis reads a JSON array of question images. */
public class QuestionImageListTypeHandler extends JacksonTypeHandler {
    private static final TypeReference<List<QuestionImage>> IMAGE_LIST = new TypeReference<>() {};

    public QuestionImageListTypeHandler(Class<?> type) {
        super(type);
    }

    @Override
    protected Object parse(String json) {
        try {
            return getObjectMapper().readValue(json, IMAGE_LIST);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid question image JSON", exception);
        }
    }
}
