package com.expensetracker.dto;

import java.util.List;

public record MeResponse(UserDto user, List<TenantMembershipDto> tenants) {
}
