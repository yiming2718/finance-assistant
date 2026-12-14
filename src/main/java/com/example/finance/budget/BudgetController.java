// BudgetController.java
package com.example.finance.budget;

import com.example.finance.budget.dto.*;
import com.example.finance.common.Months;
import com.example.finance.security.CurrentUserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/budgets")
public class BudgetController {

    private final BudgetService service;

    public BudgetController(BudgetService service) { this.service = service; }

    @PutMapping
    public BudgetResponse upsert(@CurrentUserId Long userId, @Valid @RequestBody UpsertBudgetRequest req) {
        return service.upsert(userId, req);
    }

    @GetMapping
    public List<BudgetResponse> list(
            @CurrentUserId Long userId,
            @RequestParam(required = false) @Pattern(regexp = Months.REGEX) String month) {
        return service.list(userId, month);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@CurrentUserId Long userId, @PathVariable Long id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();
    }
}