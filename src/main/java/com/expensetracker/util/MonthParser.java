package com.expensetracker.util;

import com.expensetracker.exception.ApiException;
import java.time.Clock;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

public final class MonthParser {

    private MonthParser() {
    }

    /** Parses "yyyy-MM"; blank/null means the current month in the application's time zone. */
    public static YearMonth parseOrCurrent(String month, Clock clock) {
        if (month == null || month.isBlank()) {
            return YearMonth.now(clock);
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest("INVALID_MONTH", "Month must be in the format yyyy-MM (for example 2026-12).");
        }
    }
}
