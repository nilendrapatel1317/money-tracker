package com.expensetracker.entity;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "tenant_memberships")
public class TenantMembership {

    @Id
    private String id;
    private String userId;
    private String tenantId;
    private Role role;
    private MembershipStatus status;
    private Instant createdAt;

    public TenantMembership() {
    }

    public TenantMembership(String userId, String tenantId, Role role, Instant now) {
        this.userId = userId;
        this.tenantId = tenantId;
        this.role = role;
        this.status = MembershipStatus.ACTIVE;
        this.createdAt = now;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public MembershipStatus getStatus() { return status; }
    public void setStatus(MembershipStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
