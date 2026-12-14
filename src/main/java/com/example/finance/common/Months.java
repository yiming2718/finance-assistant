package com.example.finance.common;

import java.time.YearMonth;

public final class Months {

    public static final String REGEX = "^\\d{4}-(0[1-9]|1[0-2])$";   // 例如 2026-12

    private Months() {}

    /** null 代表當月；格式已由 @Pattern 先驗證過。 */
    public static YearMonth resolve(String month) {
        // YearMonth.now() 回傳伺服器時區時間
        return month == null ? YearMonth.now() : YearMonth.parse(month);
    }
}