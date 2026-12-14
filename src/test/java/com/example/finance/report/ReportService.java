// report/ReportService.java
package com.example.finance.report;

import com.example.finance.common.Months;
import com.example.finance.report.dto.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ReportService {

    private final ReportRepository repository;

    public ReportService(ReportRepository repository) { this.repository = repository; }

    public MonthlySummaryResponse monthlySummary(Long userId, String month) {
        return repository.monthlySummary(userId, Months.resolve(month));
    }

    public List<CategorySpendingItem> spendingByCategory(Long userId, String month) {
        return repository.spendingByCategory(userId, Months.resolve(month));
    }
}