// CategorySpendingItem.java
package com.example.finance.report.dto;

import java.math.BigDecimal;

public record CategorySpendingItem(Long categoryId, String categoryName,
                                   BigDecimal total, BigDecimal percentage) {}