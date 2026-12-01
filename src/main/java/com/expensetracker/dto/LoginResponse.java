package com.expensetracker.dto;

import java.util.List;

/**
 * @param accessToken            same JWT that is set in the HttpOnly cookie; returned for non-browser API clients
 *                               (browser UI never stores it).
 * @param selectedTenant         the user's ACTIVE tenant (every user has exactly one; there is no workspace UI)
 */
public record LoginResponse(UserDto user, String accessToken, List<TenantMembershipDto> tenants,
                            TenantMembershipDto selectedTenant) {
}
