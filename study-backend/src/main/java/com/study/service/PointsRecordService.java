package com.study.service;

import com.study.common.BusinessException;
import com.study.vo.PointsRecordVO;
import com.study.vo.PointsRecordsVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PointsRecordService {
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PointsRecordsVO list(Long userId, int page, int pageSize, String changeType,
                                LocalDate startDate, LocalDate endDate) {
        if (page < 1 || pageSize < 1 || pageSize > 50) {
            throw new BusinessException(400, "分页参数不正确");
        }
        if (changeType != null && !changeType.isBlank()
                && !changeType.equals("earn") && !changeType.equals("consume")) {
            throw new BusinessException(400, "积分类型不正确");
        }
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new BusinessException(400, "日期范围不正确");
        }

        List<Integer> balances = jdbc.query("SELECT total_points FROM users WHERE id = ?",
                (rs, row) -> rs.getInt(1), userId);
        if (balances.isEmpty()) {
            throw new BusinessException(404, "用户不存在");
        }

        StringBuilder where = new StringBuilder(" WHERE user_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (changeType != null && !changeType.isBlank()) {
            where.append(" AND change_type = ?");
            args.add(changeType);
        }
        if (startDate != null) {
            where.append(" AND created_at >= ?");
            args.add(startDate.atStartOfDay());
        }
        if (endDate != null) {
            where.append(" AND created_at < ?");
            args.add(endDate.plusDays(1).atStartOfDay());
        }

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM points_records" + where,
                Long.class, args.toArray());
        args.add(pageSize);
        args.add(((long) page - 1) * pageSize);
        List<PointsRecordVO> records = jdbc.query(
                "SELECT id, change_type, change_amount, source_type, description, balance_after, created_at "
                        + "FROM points_records" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, row) -> map(rs), args.toArray());

        PointsRecordsVO result = new PointsRecordsVO();
        result.setCurrentBalance(balances.get(0));
        result.setList(records);
        result.setTotal(total == null ? 0L : total);
        result.setPage(page);
        result.setPageSize(pageSize);
        result.setHasMore((long) page * pageSize < result.getTotal());
        return result;
    }

    private PointsRecordVO map(ResultSet rs) throws SQLException {
        PointsRecordVO record = new PointsRecordVO();
        record.setId(rs.getLong("id"));
        String type = rs.getString("change_type");
        record.setChangeType(type);
        int amount = Math.abs(rs.getInt("change_amount"));
        record.setChangeAmount("consume".equals(type) ? -amount : amount);
        record.setSourceType(rs.getString("source_type"));
        record.setDescription(rs.getString("description"));
        record.setBalanceAfter(rs.getInt("balance_after"));
        record.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        return record;
    }
}
