package com.expensetracker.integration;

import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantStatus;
import com.expensetracker.support.AbstractIntegrationTest;
import com.expensetracker.tenant.TenantDatabaseFactory;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TEST 10: a tenant whose database could not be initialised must never become ACTIVE. */
class ProvisioningFailureIT extends AbstractIntegrationTest {

    @MockitoSpyBean TenantDatabaseFactory databaseFactory;

    @Test
    void failedProvisioningLeavesTenantFailedAndBlocksAccessUntilRetrySucceeds() throws Exception {
        doThrow(new IllegalStateException("simulated mongo failure")).when(databaseFactory).initialize(anyString());

        String email = "fail-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        String tenantName = "Doomed " + UUID.randomUUID().toString().substring(0, 6); // tenant is named after the user
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + tenantName + "\",\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("TENANT_PROVISIONING_FAILED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("simulated"))));

        Tenant tenant = tenantRepository.findAll().stream().filter(t -> tenantName.equals(t.getTenantName())).findFirst().orElseThrow();
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.FAILED);
        assertThat(tenant.getFailureReason()).isEqualTo("IllegalStateException");
        assertThat(mongoClient.listDatabaseNames().into(new ArrayList<>())).doesNotContain(tenant.getDatabaseName());

        // The account exists, but the tenant is unusable.
        String token = login(email); // login retries provisioning too, but the mock still throws, so it stays FAILED
        mvc.perform(get("/api/expenses").header("Authorization", "Bearer " + token).header("X-Tenant-ID", tenant.getTenantId()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("TENANT_NOT_ACTIVE"));
        addExpense(token, tenant.getTenantId(), "nope", "1.00").andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/select-tenant").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + token).content("{\"tenantId\":\"" + tenant.getTenantId() + "\"}"))
                .andExpect(status().isForbidden());
        assertThat(mongoClient.listDatabaseNames().into(new ArrayList<>())).doesNotContain(tenant.getDatabaseName());

        // Infrastructure recovered: the next login quietly retries (FAILED -> PROVISIONING -> ACTIVE).
        doCallRealMethod().when(databaseFactory).initialize(anyString());
        token = login(email);
        assertThat(tenantRepository.findByTenantId(tenant.getTenantId()).orElseThrow().getStatus()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(mongoClient.listDatabaseNames().into(new ArrayList<>())).contains(tenant.getDatabaseName());
        addExpense(token, tenant.getTenantId(), "works now", "1.00").andExpect(status().isCreated());
    }
}
