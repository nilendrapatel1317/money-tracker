package com.expensetracker.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * Tenant lifecycle. Only ACTIVE tenants may use tenant APIs.
 * PROVISIONING -> ACTIVE | FAILED ; FAILED -> PROVISIONING (retry) ;
 * ACTIVE -> SUSPENDED | INACTIVE ; SUSPENDED -> ACTIVE | INACTIVE ; INACTIVE -> ACTIVE
 */
public enum TenantStatus {
    PROVISIONING, ACTIVE, FAILED, SUSPENDED, INACTIVE;

    public Set<TenantStatus> allowedNext() {
        return switch (this) {
            case PROVISIONING -> EnumSet.of(ACTIVE, FAILED);
            case FAILED -> EnumSet.of(PROVISIONING);
            case ACTIVE -> EnumSet.of(SUSPENDED, INACTIVE);
            case SUSPENDED -> EnumSet.of(ACTIVE, INACTIVE);
            case INACTIVE -> EnumSet.of(ACTIVE);
        };
    }
}
