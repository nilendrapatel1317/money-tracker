package com.expensetracker.integration;

import com.expensetracker.entity.Role;
import com.expensetracker.entity.TenantMembership;
import com.expensetracker.entity.TenantStatus;
import com.expensetracker.repository.master.TenantMembershipRepository;
import com.expensetracker.support.AbstractIntegrationTest;
import com.expensetracker.tenant.TenantContext;
import java.time.Instant;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tests 1-9 of the isolation matrix (test 10 lives in ProvisioningFailureIT). */
class TenantIsolationIT extends AbstractIntegrationTest {

    @Autowired TenantMembershipRepository membershipRepository;

    /** TEST 1 */
    @Test
    void tenantAExpenseIsStoredOnlyInTenantADatabase() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        assertThat(databaseOf(a.tenantId())).isNotEqualTo(databaseOf(b.tenantId()));

        addExpense(a.token(), a.tenantId(), "Office Lunch", "250.00").andExpect(status().isCreated());

        assertThat(rawExpenseCount(a.tenantId())).isEqualTo(1);
        assertThat(rawExpenseCount(b.tenantId())).isZero();
    }

    /** TEST 2 */
    @Test
    void tenantBCannotSeeTenantAExpenses() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        addExpense(a.token(), a.tenantId(), "Secret A expense", "99.50").andExpect(status().isCreated());

        listExpenses(b.token(), b.tenantId(), "").andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/expenses/summary").header("Authorization", "Bearer " + b.token()).header("X-Tenant-ID", b.tenantId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalTransactions").value(0));
        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1));
    }

    /** TEST 3 */
    @Test
    void userCannotUseAnotherTenantsIdInHeader() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        createExpenseId(b, "B private", "10.00");

        listExpenses(a.token(), b.tenantId(), "").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("TENANT_ACCESS_DENIED"));
        addExpense(a.token(), b.tenantId(), "injected", "1.00").andExpect(status().isForbidden());
        mvc.perform(delete("/api/expenses").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", b.tenantId()))
                .andExpect(status().isForbidden());

        assertThat(rawExpenseCount(b.tenantId())).isEqualTo(1); // B untouched
        assertThat(rawExpenseCount(a.tenantId())).isZero();     // nothing leaked into A either
        // A non-existent tenant id is indistinguishable from someone else's tenant:
        listExpenses(a.token(), "tenant_doesnotexist", "").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("TENANT_ACCESS_DENIED"));
    }

    /** TEST 4 */
    @Test
    void missingTenantHeaderIsBadRequest() throws Exception {
        Account a = registerAndLogin("a");
        mvc.perform(get("/api/expenses").header("Authorization", "Bearer " + a.token()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("TENANT_ID_MISSING"));
    }

    /** TEST 5 */
    @Test
    void invalidJwtIsUnauthorized() throws Exception {
        Account a = registerAndLogin("a");
        mvc.perform(get("/api/expenses").header("Authorization", "Bearer not.a.jwt").header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isUnauthorized());
        String tampered = a.token().substring(0, a.token().length() - 4) + "AAAA";
        mvc.perform(get("/api/expenses").header("Authorization", "Bearer " + tampered).header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/expenses").header("X-Tenant-ID", a.tenantId())).andExpect(status().isUnauthorized());
    }

    /** TEST 6 */
    @Test
    void inactiveTenantIsRejected() throws Exception {
        Account a = registerAndLogin("a");
        createExpenseId(a, "before suspension", "5.00");
        for (TenantStatus blocked : new TenantStatus[]{TenantStatus.SUSPENDED, TenantStatus.INACTIVE}) {
            var t = tenantRepository.findByTenantId(a.tenantId()).orElseThrow();
            t.setStatus(blocked);
            tenantRepository.save(t);
            listExpenses(a.token(), a.tenantId(), "").andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("TENANT_NOT_ACTIVE"));
            addExpense(a.token(), a.tenantId(), "x", "1.00").andExpect(status().isForbidden());
        }
        assertThat(rawExpenseCount(a.tenantId())).isEqualTo(1);
        // reactivation restores access
        var t = tenantRepository.findByTenantId(a.tenantId()).orElseThrow();
        t.setStatus(TenantStatus.ACTIVE);
        tenantRepository.save(t);
        listExpenses(a.token(), a.tenantId(), "").andExpect(status().isOk());
    }

    /** TEST 7 */
    @Test
    void tenantACannotDeleteTenantBExpense() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        String bExpenseId = createExpenseId(b, "B expense", "42.00");

        // Using A's own (valid) tenant: B's id simply does not exist there.
        deleteExpense(a.token(), a.tenantId(), bExpenseId).andExpect(status().isNotFound());
        // Using B's tenant header: membership check blocks it.
        deleteExpense(a.token(), b.tenantId(), bExpenseId).andExpect(status().isForbidden());
        // Reading it from A's tenant also reveals nothing.
        mvc.perform(get("/api/expenses/" + bExpenseId).header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isNotFound());

        assertThat(rawExpenseCount(b.tenantId())).isEqualTo(1);
        listExpenses(b.token(), b.tenantId(), "").andExpect(jsonPath("$.data[0].id").value(bExpenseId));
    }

    /** TEST 8 */
    @Test
    void clearAllOnlyAffectsOwnTenant() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        createExpenseId(a, "A1", "1.00");
        createExpenseId(a, "A2", "2.00");
        createExpenseId(b, "B1", "3.00");

        mvc.perform(delete("/api/expenses").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.trashedCount").value(2));

        // soft delete: A's rows still exist but are all trashed; B's single row is untouched and still active
        assertThat(rawExpenseCount(a.tenantId())).isEqualTo(2);
        assertThat(rawCount(a.tenantId(), new org.bson.Document("isTrashed", true))).isEqualTo(2);
        assertThat(rawExpenseCount(b.tenantId())).isEqualTo(1);
        assertThat(rawCount(b.tenantId(), new org.bson.Document("isTrashed", true))).isZero();
        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(0));
        listExpenses(b.token(), b.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1));
        // master registry untouched
        assertThat(tenantRepository.findByTenantId(a.tenantId())).isPresent();
        assertThat(tenantRepository.findByTenantId(b.tenantId())).isPresent();
    }

    /** TEST 9 (integration part): MockMvc runs on this very thread, so any leaked context would be visible. */
    @Test
    void tenantContextDoesNotLeakBetweenRequestsOnTheSameThread() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        createExpenseId(a, "A only", "7.00");
        assertThat(TenantContext.current()).isEmpty();

        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1));
        assertThat(TenantContext.current()).isEmpty();

        // Same thread, next request with no tenant header must NOT inherit A's context.
        mvc.perform(get("/api/expenses").header("Authorization", "Bearer " + a.token())).andExpect(status().isBadRequest());
        assertThat(TenantContext.current()).isEmpty();

        // And a request for B right after A sees B's data only.
        listExpenses(b.token(), b.tenantId(), "").andExpect(jsonPath("$.data.length()").value(0));
        assertThat(TenantContext.current()).isEmpty();
        // Even a failing request cleans up.
        deleteExpense(a.token(), a.tenantId(), new ObjectId().toHexString()).andExpect(status().isNotFound());
        assertThat(TenantContext.current()).isEmpty();
    }

    /** Role enforcement inside a tenant: a plain USER cannot clear all or delete others' expenses. */
    @Test
    void plainUserCannotClearAllOrDeleteOthersExpenses() throws Exception {
        Account admin = registerAndLogin("admin");
        Account member = registerAndLogin("member");
        String adminExpense = createExpenseId(admin, "Admin expense", "10.00");
        // grant `member` a USER membership in admin's tenant (as an admin invitation flow eventually would)
        String memberUserId = com.jayway.jsonpath.JsonPath.read(
                mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + member.token()))
                        .andReturn().getResponse().getContentAsString(), "$.data.user.id");
        membershipRepository.save(new TenantMembership(memberUserId, admin.tenantId(), Role.USER, Instant.now()));

        addExpense(member.token(), admin.tenantId(), "Member expense", "3.00").andExpect(status().isCreated());
        mvc.perform(delete("/api/expenses").header("Authorization", "Bearer " + member.token()).header("X-Tenant-ID", admin.tenantId()))
                .andExpect(status().isForbidden());
        deleteExpense(member.token(), admin.tenantId(), adminExpense).andExpect(status().isForbidden());
        assertThat(rawExpenseCount(admin.tenantId())).isEqualTo(2);
    }
}
