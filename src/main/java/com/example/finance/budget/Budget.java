// Budget.java
package com.example.finance.budget;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "budgets")
public class Budget {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(name = "budget_month", nullable = false, length = 7)
    private String budgetMonth;          // 格式 yyyy-MM

    @Column(name = "limit_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal limitAmount;

    protected Budget() {}

    public Budget(Long userId, Long categoryId, String budgetMonth, BigDecimal limitAmount) {
        this.userId = userId;
        this.categoryId = categoryId;
        this.budgetMonth = budgetMonth;
        this.limitAmount = limitAmount;
    }

    public void changeLimit(BigDecimal limitAmount) { this.limitAmount = limitAmount; }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public Long getCategoryId() { return categoryId; }
    public String getBudgetMonth() { return budgetMonth; }
    public BigDecimal getLimitAmount() { return limitAmount; }
}