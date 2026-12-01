package com.expensetracker.tenant;

import com.expensetracker.dto.TenantMembershipDto;
import com.expensetracker.entity.MembershipStatus;
import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantMembership;
import com.expensetracker.repository.master.TenantMembershipRepository;
import com.expensetracker.repository.master.TenantRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Read access to the central registry (tenants + memberships). Always hits the master database. */
@Service
public class TenantRegistryService {

    private final TenantRepository tenantRepository;
    private final TenantMembershipRepository membershipRepository;

    public TenantRegistryService(TenantRepository tenantRepository, TenantMembershipRepository membershipRepository) {
        this.tenantRepository = tenantRepository;
        this.membershipRepository = membershipRepository;
    }

    public Optional<Tenant> findTenant(String tenantId) {
        return tenantRepository.findByTenantId(tenantId);
    }

    public Optional<TenantMembership> findActiveMembership(String userId, String tenantId) {
        return membershipRepository.findByUserIdAndTenantIdAndStatus(userId, tenantId, MembershipStatus.ACTIVE);
    }

    public List<TenantMembershipDto> listTenantsForUser(String userId) {
        List<TenantMembership> memberships = membershipRepository.findByUserIdAndStatus(userId, MembershipStatus.ACTIVE);
        Map<String, Tenant> tenants = tenantRepository
                .findByTenantIdIn(memberships.stream().map(TenantMembership::getTenantId).toList())
                .stream().collect(Collectors.toMap(Tenant::getTenantId, Function.identity()));
        return memberships.stream()
                .filter(m -> tenants.containsKey(m.getTenantId()))
                .map(m -> {
                    Tenant t = tenants.get(m.getTenantId());
                    return new TenantMembershipDto(t.getTenantId(), t.getTenantName(), m.getRole(), t.getStatus());
                })
                .sorted(java.util.Comparator.comparing(TenantMembershipDto::tenantName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}
