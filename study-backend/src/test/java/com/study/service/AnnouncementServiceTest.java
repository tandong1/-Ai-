package com.study.service;

import com.study.common.BusinessException;
import com.study.controller.AnnouncementController;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AnnouncementServiceTest {
    JdbcTemplate jdbc;
    AnnouncementService service;
    MockMvc mvc;
    @BeforeEach void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:announcements;MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("DROP TABLE IF EXISTS announcements");
        jdbc.execute("CREATE TABLE announcements (id BIGINT PRIMARY KEY, title VARCHAR(100), summary VARCHAR(200), content TEXT, enabled BOOLEAN, is_pinned BOOLEAN, sort_order INT, publish_at TIMESTAMP, expire_at TIMESTAMP, updated_at TIMESTAMP)");
        service = new AnnouncementService(jdbc, Clock.fixed(Instant.parse("2026-12-29T04:00:00Z"), ZoneOffset.UTC));
        mvc = MockMvcBuilders.standaloneSetup(new AnnouncementController(service)).build();
    }
    void add(long id, boolean enabled, boolean pinned, int order, String start, String end) {
        jdbc.update("INSERT INTO announcements VALUES (?, ?, NULL, ?, ?, ?, ?, ?, ?, ?)", id, "公告" + id,
                "第一段\n第二段", enabled, pinned, order, LocalDateTime.parse(start),
                end == null ? null : LocalDateTime.parse(end), LocalDateTime.parse(start));
    }
    @Test void filtersBoundariesAndUsesShanghaiTime() {
        add(1, true, false, 0, "2026-12-29T12:00:00", null);
        add(2, true, false, 0, "2026-12-28T12:00:00", "2026-12-29T12:00:00");
        add(3, true, false, 0, "2026-12-29T12:00:01", null);
        add(4, false, false, 0, "2026-12-28T12:00:00", null);
        var page = service.list(1, 3);
        assertEquals(1L, page.getTotal());
        assertEquals(1L, page.getList().get(0).getId());
        assertEquals("2026-12-29T12:00+08:00", page.getList().get(0).getPublishAt().toString());
        for (long id : new long[]{2, 3, 4, 999}) assertEquals(404, assertThrows(BusinessException.class, () -> service.detail(id)).getCode());
    }
    @Test void sortsPagesAndBuildsPlainTextSummary() {
        add(1, true, false, 100, "2026-12-29T11:00:00", null);
        add(2, true, true, 0, "2026-12-29T11:00:00", null);
        add(3, true, true, 0, "2026-12-29T11:00:00", null);
        var first = service.list(1, 2);
        assertEquals(3L, first.getTotal());
        assertTrue(first.getHasMore());
        assertEquals(3L, first.getList().get(0).getId());
        assertEquals(2L, first.getList().get(1).getId());
        assertEquals("第一段 第二段", first.getList().get(0).getSummary());
        assertNull(first.getList().get(0).getContent());
        assertEquals(1L, service.list(2, 2).getList().get(0).getId());
        assertFalse(service.list(2, 2).getHasMore());
        assertEquals("第一段\n第二段", service.detail(1).getContent());
    }
    @Test void editsAndDisablingTakeEffectImmediately() {
        add(1, true, false, 0, "2026-12-29T11:00:00", null);
        assertEquals("公告1", service.detail(1).getTitle());
        jdbc.update("UPDATE announcements SET title = '修改公告', summary = '配置摘要' WHERE id=1");
        assertEquals("修改公告", service.detail(1).getTitle());
        assertEquals("配置摘要", service.list(1, 3).getList().get(0).getSummary());
        jdbc.update("UPDATE announcements SET enabled = FALSE WHERE id=1");
        assertTrue(service.list(1, 3).getList().isEmpty());
        assertThrows(BusinessException.class, () -> service.detail(1));
    }
    @Test void authenticationRejectsAnonymousButAllowsValidToken() throws Exception {
        var jwt = org.mockito.Mockito.mock(com.study.util.JwtUtil.class);
        org.mockito.Mockito.when(jwt.validateToken("valid")).thenReturn(true);
        org.mockito.Mockito.when(jwt.getUserIdFromToken("valid")).thenReturn("1");
        var secured = MockMvcBuilders.standaloneSetup(new AnnouncementController(service))
                .addInterceptors(new com.study.config.JwtInterceptor(jwt)).build();
        secured.perform(get("/announcements")).andExpect(status().isUnauthorized());
        secured.perform(get("/announcements").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk());
    }
    @Test void returnsHttpErrorsAndOmitsContentFromList() throws Exception {
        mvc.perform(get("/announcements?page=0")).andExpect(status().isBadRequest());
        mvc.perform(get("/announcements?pageSize=21")).andExpect(status().isBadRequest());
        mvc.perform(get("/announcements?page=bad")).andExpect(status().isBadRequest());
        mvc.perform(get("/announcements/999")).andExpect(status().isNotFound());
        add(1, true, false, 0, "2026-12-29T11:00:00", null);
        mvc.perform(get("/announcements")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].content").doesNotExist())
                .andExpect(jsonPath("$.data.list[0].isPinned").value(false));
    }
    @Test void homeSelectsBySortRatherThanPinAndFeedIncludesSortedFullContent() throws Exception {
        add(1, true, false, 100, "2026-12-29T11:00:00", null);
        add(2, true, true, 1, "2026-12-29T11:00:00", null);
        add(3, true, true, 5, "2026-12-29T11:00:00", null);
        add(4, true, false, 50, "2026-12-29T11:00:00", null);
        add(5, false, true, 999, "2026-12-29T11:00:00", null);
        assertEquals(1L, service.home().getId());
        var feed = service.feed(1, 2, 1L);
        assertEquals(3L, feed.getTotal());
        assertEquals(3L, feed.getList().get(0).getId());
        assertEquals(2L, feed.getList().get(1).getId());
        assertEquals("第一段\n第二段", feed.getList().get(0).getContent());
        assertEquals(4L, service.feed(2, 2, 1L).getList().get(0).getId());
        mvc.perform(get("/announcements/home")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1));
        mvc.perform(get("/announcements/feed?excludeId=1&pageSize=2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.list[0].content").value("第一段\n第二段"));
    }
    @Test void homeEmptyAndVisibilityRulesApplyToFeed() {
        assertNull(service.home());
        add(1, true, true, 100, "2026-12-30T11:00:00", null);
        add(2, true, true, 200, "2026-12-28T11:00:00", "2026-12-29T12:00:00");
        assertNull(service.home());
        assertEquals(0L, service.feed(1, 5, null).getTotal());
        assertThrows(BusinessException.class, () -> service.feed(0, 5, null));
    }
}
