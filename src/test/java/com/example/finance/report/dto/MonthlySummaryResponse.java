// MonthlySummaryResponse.java
package com.example.finance.report.dto;

import java.math.BigDecimal;

public record MonthlySummaryResponse(String month, BigDecimal totalIncome,
                                     BigDecimal totalExpense, BigDecimal net) {}