// dto/BudgetResponse.java
package com.example.finance.budget.dto;

import com.example.finance.budget.Budget;
import java.math.BigDecimal;

public record BudgetResponse(Long id, Long categoryId, String month, BigDecimal limitAmount) {
    public static BudgetResponse from(Budget b) {
        return new BudgetResponse(b.getId(), b.getCategoryId(), b.getBudgetMonth(), b.getLimitAmount());
    }
}