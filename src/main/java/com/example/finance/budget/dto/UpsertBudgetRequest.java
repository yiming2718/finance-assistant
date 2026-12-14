// dto/UpsertBudgetRequest.java
package com.example.finance.budget.dto;

import com.example.finance.common.Months;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record UpsertBudgetRequest(
        @NotNull Long categoryId,
        @NotBlank @Pattern(regexp = Months.REGEX) String month,
        @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal limitAmount) {}