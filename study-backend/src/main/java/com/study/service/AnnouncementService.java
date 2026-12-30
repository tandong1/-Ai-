package com.study.service;

import com.study.common.BusinessException;
import com.study.vo.AnnouncementVO;
import com.study.vo.PageVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;

@Service
public class AnnouncementService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String VISIBLE = "enabled = TRUE AND publish_at <= ? AND (expire_at IS NULL OR expire_at > ?)";
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public AnnouncementService(JdbcTemplate jdbc) { this(jdbc, Clock.systemUTC()); }
    public AnnouncementService(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public PageVO<AnnouncementVO> list(int page, int pageSize) {
        return page(page, pageSize, null, false);
    }

    /** Home selection deliberately ignores pinning. */
    public AnnouncementVO home() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZONE);
        var items = jdbc.query("SELECT * FROM announcements WHERE " + VISIBLE
                + " ORDER BY sort_order DESC, publish_at DESC, id DESC LIMIT 1",
                (rs, row) -> map(rs, false), now, now);
        return items.isEmpty() ? null : items.get(0);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public PageVO<AnnouncementVO> feed(int page, int pageSize, Long excludeId) {
        return page(page, pageSize, excludeId, true);
    }

    private PageVO<AnnouncementVO> page(int page, int pageSize, Long excludeId, boolean content) {
        if (page < 1 || pageSize < 1 || pageSize > 20) throw new BusinessException(400, "分页参数不正确");
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZONE);
        String where = VISIBLE + (excludeId == null ? "" : " AND id <> ?");
        var args = new java.util.ArrayList<Object>();
        args.add(now);
        args.add(now);
        if (excludeId != null) args.add(excludeId);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM announcements WHERE " + where, Long.class, args.toArray());
        args.add(pageSize);
        args.add(((long) page - 1) * pageSize);
        var items = jdbc.query("SELECT * FROM announcements WHERE " + where
                + " ORDER BY is_pinned DESC, sort_order DESC, publish_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, row) -> map(rs, content), args.toArray());
        return PageVO.of(items, total == null ? 0 : total, page, pageSize);
    }

    public AnnouncementVO detail(long id) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZONE);
        var items = jdbc.query("SELECT * FROM announcements WHERE id = ? AND " + VISIBLE,
                (rs, row) -> map(rs, true), id, now, now);
        if (items.isEmpty()) throw new BusinessException(404, "公告已下线或不存在");
        return items.get(0);
    }

    private AnnouncementVO map(ResultSet rs, boolean detail) throws SQLException {
        AnnouncementVO vo = new AnnouncementVO();
        vo.setId(rs.getLong("id"));
        vo.setTitle(rs.getString("title"));
        String content = rs.getString("content");
        String summary = rs.getString("summary");
        if (summary == null || summary.isBlank()) {
            String plain = content.replaceAll("(?U)\\s+", " ").trim();
            int length = plain.codePointCount(0, plain.length());
            summary = plain.substring(0, plain.offsetByCodePoints(0, Math.min(80, length))) + (length > 80 ? "…" : "");
        }
        vo.setSummary(summary);
        vo.setIsPinned(rs.getBoolean("is_pinned"));
        vo.setPublishAt(time(rs, "publish_at"));
        vo.setExpireAt(time(rs, "expire_at"));
        vo.setUpdatedAt(time(rs, "updated_at"));
        if (detail) vo.setContent(content);
        return vo;
    }

    private OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.atZone(ZONE).toOffsetDateTime();
    }
}
