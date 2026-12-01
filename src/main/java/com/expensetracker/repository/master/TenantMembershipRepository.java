package com.expensetracker.repository.master;

import com.expensetracker.entity.MembershipStatus;
import com.expensetracker.entity.TenantMembership;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface TenantMembershipRepository extends MongoRepository<TenantMembership, String> {

    Optional<TenantMembership> findByUserIdAndTenantIdAndStatus(String userId, String tenantId, MembershipStatus status);

    List<TenantMembership> findByUserIdAndStatus(String userId, MembershipStatus status);

    void deleteByTenantId(String tenantId);
}
