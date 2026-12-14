// report/ReportController.java
package com.example.finance.report;

import com.example.finance.common.Months;
import com.example.finance.report.dto.*;
import com.example.finance.security.CurrentUserId;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService service;

    public ReportController(ReportService service) { this.service = service; }

    @GetMapping("/monthly-summary")
    public MonthlySummaryResponse monthlySummary(
            @CurrentUserId Long userId,
            @RequestParam(required = false) @Pattern(regexp = Months.REGEX) String month) {
        return service.monthlySummary(userId, month);
    }

    @GetMapping("/spending-by-category")
    public List<CategorySpendingItem> spendingByCategory(
            @CurrentUserId Long userId,
            @RequestParam(required = false) @Pattern(regexp = Months.REGEX) String month) {
        return service.spendingByCategory(userId, month);
    }
}