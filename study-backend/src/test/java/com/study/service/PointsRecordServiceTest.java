package com.study.service;

import com.study.common.BusinessException;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PointsRecordServiceTest {
    private JdbcTemplate jdbc;
    private PointsRecordService service;

    @BeforeEach
    void setUp() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:points_records;MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE users (id BIGINT PRIMARY KEY, total_points INT NOT NULL)");
        jdbc.execute("""
                CREATE TABLE points_records (
                  id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, change_type VARCHAR(20),
                  change_amount INT, source_type VARCHAR(30), description VARCHAR(255),
                  balance_after INT, created_at TIMESTAMP)
                """);
        jdbc.update("INSERT INTO users VALUES (3,85),(4,900)");
        jdbc.update("""
                INSERT INTO points_records VALUES
                  (1,3,'earn',5,'daily_challenge','完成科目挑战',105,'2026-12-29 10:00:00'),
                  (2,3,'consume',20,'exchange','兑换礼物',85,'2026-12-30 11:00:00'),
                  (3,3,'earn',2,'bonus','刮奖奖励',87,'2026-12-30 11:00:00'),
                  (4,4,'earn',900,'bonus','其他用户的奖励',900,'2026-12-30 12:00:00')
                """);
        service = new PointsRecordService(jdbc);
    }

    @Test
    void returnsOnlyCurrentUsersLedgerWithSignedAmountsAndStablePaging() {
        var first = service.list(3L, 1, 2, null, null, null);
        assertEquals(85, first.getCurrentBalance());
        assertEquals(3L, first.getTotal());
        assertTrue(first.getHasMore());
        assertEquals(3L, first.getList().get(0).getId());
        assertEquals(2, first.getList().get(0).getChangeAmount());
        assertEquals(2L, first.getList().get(1).getId());
        assertEquals(-20, first.getList().get(1).getChangeAmount());
        assertEquals(85, first.getList().get(1).getBalanceAfter());

        var second = service.list(3L, 2, 2, null, null, null);
        assertFalse(second.getHasMore());
        assertEquals(1L, second.getList().get(0).getId());
    }

    @Test
    void filtersByTypeAndInclusiveDateWithoutLeakingOtherUsers() {
        var result = service.list(3L, 1, 20, "earn",
                LocalDate.of(2026, 12, 30), LocalDate.of(2026, 12, 30));
        assertEquals(1L, result.getTotal());
        assertEquals(3L, result.getList().get(0).getId());
        assertThrows(BusinessException.class, () -> service.list(3L, 0, 20, null, null, null));
        assertThrows(BusinessException.class, () -> service.list(3L, 1, 20, "invalid", null, null));
    }
}
