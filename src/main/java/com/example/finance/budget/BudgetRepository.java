// BudgetRepository.java
package com.example.finance.budget;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface BudgetRepository extends JpaRepository<Budget, Long> {
    Optional<Budget> findByUserIdAndCategoryIdAndBudgetMonth(Long userId, Long categoryId, String budgetMonth);
    List<Budget> findByUserIdAndBudgetMonthOrderByIdAsc(Long userId, String budgetMonth);
    Optional<Budget> findByIdAndUserId(Long id, Long userId);
}