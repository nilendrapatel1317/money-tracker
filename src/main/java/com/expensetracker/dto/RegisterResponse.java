package com.expensetracker.dto;

public record RegisterResponse(UserDto user, TenantMembershipDto tenant) {
}
