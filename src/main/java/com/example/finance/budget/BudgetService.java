// BudgetService.java
package com.example.finance.budget;

import com.example.finance.budget.dto.*;
import com.example.finance.category.*;
import com.example.finance.common.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class BudgetService {

    private final BudgetRepository budgetRepo;
    private final CategoryRepository categoryRepo;

    public BudgetService(BudgetRepository budgetRepo, CategoryRepository categoryRepo) {
        this.budgetRepo = budgetRepo;
        this.categoryRepo = categoryRepo;
    }

    @Transactional
    public BudgetResponse upsert(Long userId, UpsertBudgetRequest req) {
        Category category = categoryRepo.findByIdAndUserId(req.categoryId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Category", req.categoryId()));
        if (category.getCategoryType() != CategoryType.EXPENSE) {
            throw new BusinessRuleException("Budgets can only be set for EXPENSE categories");
        }

        Budget budget = budgetRepo
                .findByUserIdAndCategoryIdAndBudgetMonth(userId, req.categoryId(), req.month())
                .map(existing -> {
                    existing.changeLimit(req.limitAmount());   // Dirty Checking
                    return existing;
                })
                .orElseGet(() -> budgetRepo.save(
                        new Budget(userId, req.categoryId(), req.month(), req.limitAmount())));
        return BudgetResponse.from(budget);
    }

    public List<BudgetResponse> list(Long userId, String month) {
        return budgetRepo.findByUserIdAndBudgetMonthOrderByIdAsc(userId, Months.resolve(month).toString())
                .stream().map(BudgetResponse::from).toList();
    }

    @Transactional
    public void delete(Long userId, Long id) {
        budgetRepo.delete(budgetRepo.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Budget", id)));
    }
}