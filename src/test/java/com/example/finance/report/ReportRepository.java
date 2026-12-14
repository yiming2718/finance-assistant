package com.example.finance.report;

import com.example.finance.report.dto.*;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.YearMonth;
import java.util.List;

@Repository
public class ReportRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ReportRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public MonthlySummaryResponse monthlySummary(Long userId, YearMonth month) {
        return jdbc.queryForObject("""
            SELECT NVL(SUM(CASE WHEN t.txn_type = 'INCOME'  THEN t.amount END), 0)  AS total_income,
                   NVL(SUM(CASE WHEN t.txn_type = 'EXPENSE' THEN -t.amount END), 0) AS total_expense
            FROM transactions t
            JOIN accounts a ON a.id = t.account_id
            WHERE a.user_id = :userId
              AND t.txn_type IN ('INCOME', 'EXPENSE')
              AND t.txn_date >= :start AND t.txn_date < :end
            """, monthParams(userId, month), (rs, i) -> {
            BigDecimal income = rs.getBigDecimal("total_income");
            BigDecimal expense = rs.getBigDecimal("total_expense");
            return new MonthlySummaryResponse(month.toString(), income, expense, income.subtract(expense));
        });
    }

    public List<CategorySpendingItem> spendingByCategory(Long userId, YearMonth month) {
        return jdbc.query("""
            SELECT t.category_id,
                   c.name AS category_name,
                   SUM(-t.amount) AS total,
                   ROUND(RATIO_TO_REPORT(SUM(-t.amount)) OVER () * 100, 2) AS percentage
            FROM transactions t
            JOIN accounts a ON a.id = t.account_id
            LEFT JOIN categories c ON c.id = t.category_id
            WHERE a.user_id = :userId
              AND t.txn_type = 'EXPENSE'
              AND t.txn_date >= :start AND t.txn_date < :end
            GROUP BY t.category_id, c.name
            ORDER BY total DESC
            """, monthParams(userId, month), (rs, i) -> {
            String name = rs.getString("category_name");
            return new CategorySpendingItem(
                    rs.getObject("category_id", Long.class),
                    name == null ? "未分類" : name,
                    rs.getBigDecimal("total"),
                    rs.getBigDecimal("percentage"));
        });
    }

    private MapSqlParameterSource monthParams(Long userId, YearMonth month) {
        return new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("start", Date.valueOf(month.atDay(1)))
                .addValue("end", Date.valueOf(month.plusMonths(1).atDay(1)));
    }
}