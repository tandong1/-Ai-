package com.study.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.study.entity.Question;
import com.study.mapper.QuestionMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionImageAdminServiceTest {
    private JdbcTemplate jdbc;
    private QuestionImageAdminService service;
    private ObjectMapper json;

    @BeforeEach void setup() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:question_images;MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE questions (id BIGINT PRIMARY KEY, question_text VARCHAR(255), question_type VARCHAR(20), media_version INT, media_locked BOOLEAN, is_used BOOLEAN DEFAULT FALSE, question_images CLOB, analysis_images CLOB)");
        jdbc.execute("CREATE TABLE question_image_assets (id VARCHAR(36) PRIMARY KEY, question_id BIGINT, usage_type VARCHAR(16), object_key VARCHAR(512), content_type VARCHAR(32), width INT, height INT, size_bytes BIGINT, status VARCHAR(16))");
        jdbc.execute("INSERT INTO questions (id,question_text,question_type,media_version,media_locked) VALUES (1,'题目','choice',0,FALSE)");
        QuestionMapper questions = mock(QuestionMapper.class);
        Question question = new Question(); question.setId(1L); question.setQuestionType("choice");
        when(questions.selectById(1L)).thenReturn(question);
        json = new ObjectMapper();
        service = new QuestionImageAdminService(questions, jdbc, json);
    }

    @Test void requiresBothArraysAndRejectsStaleVersion() throws Exception {
        ResponseStatusException missing = assertThrows(ResponseStatusException.class,
                () -> service.save(1, json.readTree("{\"mediaVersion\":0,\"questionImages\":[]}")));
        assertEquals(HttpStatus.BAD_REQUEST, missing.getStatusCode());
        ResponseStatusException conflict = assertThrows(ResponseStatusException.class,
                () -> service.save(1, json.readTree("{\"mediaVersion\":1,\"questionImages\":[],\"analysisImages\":[]}")));
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
    }

    @Test void otherQuestionAssetCannotBeBoundAndSaveIsAtomic() throws Exception {
        jdbc.execute("INSERT INTO question_image_assets VALUES ('asset-2',2,'question','learning/questions/2/question/x.png','image/png',100,100,100,'ready')");
        ResponseStatusException bad = assertThrows(ResponseStatusException.class,
                () -> service.save(1, json.readTree("{\"mediaVersion\":0,\"questionImages\":[{\"assetId\":\"asset-2\"}],\"analysisImages\":[]}")));
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());
        assertEquals(0, jdbc.queryForObject("SELECT media_version FROM questions WHERE id=1", Integer.class));
    }

    @Test void readyAssetSavesAsOrderedServerOwnedMetadata() throws Exception {
        jdbc.execute("INSERT INTO question_image_assets VALUES ('asset-1',1,'question','learning/questions/1/question/x.png','image/png',120,80,500,'ready')");
        service.save(1, json.readTree("{\"mediaVersion\":0,\"questionImages\":[{\"assetId\":\"asset-1\",\"alt\":\"示意图\"}],\"analysisImages\":[]}"));
        assertEquals(1, jdbc.queryForObject("SELECT media_version FROM questions WHERE id=1", Integer.class));
        String stored = jdbc.queryForObject("SELECT question_images FROM questions WHERE id=1", String.class);
        assertTrue(stored.contains("learning/questions/1/question/x.png"));
        assertFalse(stored.contains("evil.test"));
        ResponseStatusException external = assertThrows(ResponseStatusException.class,
                () -> service.save(1, json.readTree("{\"mediaVersion\":1,\"questionImages\":[{\"assetId\":\"asset-1\",\"url\":\"https://evil.test/x\"}],\"analysisImages\":[]}")));
        assertEquals(HttpStatus.BAD_REQUEST, external.getStatusCode());
    }

    @Test void lockedQuestionRejectsSaveAndSpoofedImageRejectsUpload() throws Exception {
        jdbc.execute("UPDATE questions SET media_locked=TRUE WHERE id=1");
        ResponseStatusException locked = assertThrows(ResponseStatusException.class,
                () -> service.save(1, json.readTree("{\"mediaVersion\":0,\"questionImages\":[],\"analysisImages\":[]}")));
        assertEquals(HttpStatus.CONFLICT, locked.getStatusCode());
        jdbc.execute("UPDATE questions SET media_locked=FALSE WHERE id=1");
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "accessKey", "test-key");
        ReflectionTestUtils.setField(service, "secretKey", "test-secret");
        ReflectionTestUtils.setField(service, "prefix", "learning/questions/");
        ReflectionTestUtils.setField(service, "bucket", "mini-program-nephew");
        ReflectionTestUtils.setField(service, "publicBase", "https://oss.test");
        ResponseStatusException fake = assertThrows(ResponseStatusException.class, () -> service.upload(1, "question",
                new MockMultipartFile("file", "fake.png", "image/png", "not a PNG".getBytes())));
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, fake.getStatusCode());
    }

    @Test void recentQuestionsShowLatestChoicesAndEffectiveLockState() {
        jdbc.execute("ALTER TABLE questions ADD COLUMN user_id BIGINT");
        jdbc.execute("ALTER TABLE questions ADD COLUMN subject VARCHAR(20)");
        jdbc.execute("ALTER TABLE questions ADD COLUMN generated_date DATE");
        jdbc.execute("UPDATE questions SET user_id=3,subject='math',generated_date='2026-12-30' WHERE id=1");
        jdbc.execute("INSERT INTO questions (id,user_id,subject,question_text,question_type,generated_date,media_locked,is_used) "
                + "VALUES (2,3,'math','填空题','fill','2026-12-30',FALSE,FALSE),"
                + "(3,4,'english','新选择题','choice','2026-12-31',FALSE,TRUE)");

        var recent = service.recent();
        assertEquals(2, recent.size());
        assertEquals(3L, recent.get(0).getId());
        assertEquals("新选择题", recent.get(0).getQuestionText());
        assertTrue(recent.get(0).getMediaLocked());
        assertEquals(1L, recent.get(1).getId());
        assertFalse(recent.get(1).getMediaLocked());
    }
}
