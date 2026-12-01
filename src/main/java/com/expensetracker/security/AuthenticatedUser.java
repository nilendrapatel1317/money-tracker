package com.expensetracker.security;

/** Principal for an authenticated account (identity only; tenant access is decided separately per request). */
public record AuthenticatedUser(String userId, String email) {
}
