package com.study.handler;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.study.entity.QuestionImage;
import com.study.mapper.QuestionMapper;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionImageListTypeHandlerTest {
    @Test
    void readsDatabaseJsonAsQuestionImageObjectsInOrder() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getString("question_images")).thenReturn("""
                [{"assetId":"first","objectKey":"learning/questions/1/first.png","width":900,"height":520},
                 {"assetId":"second","objectKey":"learning/questions/1/second.png","width":900,"height":520}]
                """);

        Object parsed = new QuestionImageListTypeHandler(List.class)
                .getNullableResult(resultSet, "question_images");

        assertInstanceOf(List.class, parsed);
        List<?> images = (List<?>) parsed;
        assertEquals(2, images.size());
        assertInstanceOf(QuestionImage.class, images.get(0));
        assertEquals("first", ((QuestionImage) images.get(0)).getAssetId());
        assertEquals("second", ((QuestionImage) images.get(1)).getAssetId());
    }

    @Test
    void questionMapperLoadsImageObjectsFromDatabaseJson() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:typed_question_images;MODE=MySQL;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("""
                CREATE TABLE questions (
                  id BIGINT PRIMARY KEY, user_id BIGINT, subject VARCHAR(20), difficulty VARCHAR(20),
                  question_type VARCHAR(20), question_text VARCHAR(255), options CLOB,
                  correct_answer VARCHAR(255), analysis VARCHAR(255), question_images CLOB,
                  analysis_images CLOB, media_version INT, media_locked BOOLEAN,
                  knowledge_point VARCHAR(255), knowledge_base_id BIGINT, generated_date DATE,
                  is_used BOOLEAN, created_at TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO questions (id,user_id,subject,difficulty,question_type,question_text,
                    options,correct_answer,analysis,question_images,analysis_images,
                    media_version,media_locked,generated_date,is_used)
                VALUES (1,3,'math','easy','choice','图中有多少个苹果？','["12个","10个"]',
                    'A','12个','[{"assetId":"apples","objectKey":"learning/questions/apples.png"}]',
                    '[]',1,FALSE,CURRENT_DATE,FALSE)
                """);

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), source));
        configuration.addMapper(QuestionMapper.class);
        var factory = new MybatisSqlSessionFactoryBuilder().build(configuration);
        try (SqlSession session = factory.openSession()) {
            var question = session.getMapper(QuestionMapper.class).selectById(1L);
            assertInstanceOf(QuestionImage.class, question.getQuestionImages().get(0));
            assertEquals("apples", question.getQuestionImages().get(0).getAssetId());
            assertEquals(List.of(), question.getAnalysisImages());
        }
    }
}
