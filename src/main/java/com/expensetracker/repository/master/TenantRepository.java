package com.expensetracker.repository.master;

import com.expensetracker.entity.Tenant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface TenantRepository extends MongoRepository<Tenant, String> {

    Optional<Tenant> findByTenantId(String tenantId);

    List<Tenant> findByStatus(com.expensetracker.entity.TenantStatus status);

    List<Tenant> findByTenantIdIn(Collection<String> tenantIds);
}
