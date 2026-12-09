package com.expensetracker.integration;

import com.jayway.jsonpath.JsonPath;
import com.expensetracker.service.TrashPurgeService;
import com.expensetracker.support.AbstractIntegrationTest;
import com.expensetracker.tenant.TenantContext;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Soft delete: Trash (isTrashed), permanent delete (isDeleted), 30-day auto delete. Rows are never removed from MongoDB. */
class TrashIT extends AbstractIntegrationTest {

    @Autowired TrashPurgeService purgeService;

    private org.springframework.test.web.servlet.ResultActions summary(Account a) throws Exception {
        return mvc.perform(get("/api/expenses/summary").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()));
    }

    private org.springframework.test.web.servlet.ResultActions trashList(Account a) throws Exception {
        return mvc.perform(get("/api/expenses/trash").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()));
    }

    private org.springframework.test.web.servlet.ResultActions trashList(Account a, String query) throws Exception {
        return mvc.perform(get("/api/expenses/trash" + query).header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()));
    }

    private org.springframework.test.web.servlet.ResultActions call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, Account a) throws Exception {
        return mvc.perform(b.header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()));
    }

    @Test
    void deleteMovesToTrashHidesFromListAndTotalsButKeepsTheRow() throws Exception {
        Account a = registerAndLogin("a");
        String keep = createExpenseId(a, "Keep", "100.00");
        String gone = createExpenseId(a, "Trash me", "40.50");

        deleteExpense(a.token(), a.tenantId(), gone).andExpect(status().isOk());

        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].id").value(keep));
        summary(a).andExpect(jsonPath("$.data.totalAmount").value(100.00)).andExpect(jsonPath("$.data.totalTransactions").value(1));
        mvc.perform(get("/api/expenses/" + gone).header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isNotFound());
        deleteExpense(a.token(), a.tenantId(), gone).andExpect(status().isNotFound()); // already trashed

        trashList(a).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(gone)).andExpect(jsonPath("$.data[0].daysRemaining").value(30));

        Document raw = rawDoc(a.tenantId(), gone); // still in the database with the flags set
        assertThat(raw).isNotNull();
        assertThat(raw.getBoolean("isTrashed")).isTrue();
        assertThat(raw.getBoolean("isDeleted")).isFalse();
        assertThat(raw.get("trashedAt")).isNotNull();
        assertThat(rawDoc(a.tenantId(), keep).getBoolean("isTrashed")).isFalse();
    }

    @Test
    void newExpensesStartWithBothFlagsFalse() throws Exception {
        Account a = registerAndLogin("a");
        Document raw = rawDoc(a.tenantId(), createExpenseId(a, "fresh", "1.00"));
        assertThat(raw.getBoolean("isTrashed")).isFalse();
        assertThat(raw.getBoolean("isDeleted")).isFalse();
    }

    @Test
    void restoreBringsItBackAndDeleteFromTrashSetsIsDeletedButKeepsTheRow() throws Exception {
        Account a = registerAndLogin("a");
        String id = createExpenseId(a, "Lunch", "20.00");
        deleteExpense(a.token(), a.tenantId(), id).andExpect(status().isOk());

        call(post("/api/expenses/" + id + "/restore"), a).andExpect(status().isOk());
        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1));
        trashList(a).andExpect(jsonPath("$.data.length()").value(0));
        assertThat(rawDoc(a.tenantId(), id).getBoolean("isTrashed")).isFalse();

        deleteExpense(a.token(), a.tenantId(), id).andExpect(status().isOk());
        call(delete("/api/expenses/trash/" + id), a).andExpect(status().isOk());

        trashList(a).andExpect(jsonPath("$.data.length()").value(0)); // invisible to the user
        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(0));
        call(post("/api/expenses/" + id + "/restore"), a).andExpect(status().isNotFound());
        call(delete("/api/expenses/trash/" + id), a).andExpect(status().isNotFound());
        Document raw = rawDoc(a.tenantId(), id); // but present in the database
        assertThat(raw).isNotNull();
        assertThat(raw.getBoolean("isDeleted")).isTrue();
        assertThat(raw.get("deletedAt")).isNotNull();
    }

    @Test
    void trashedItemsExpireAfter30DaysAndAreMarkedDeletedByTheAutoPurge() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        var colA = mongoClient.getDatabase(databaseOf(a.tenantId())).getCollection("expenses");
        var colB = mongoClient.getDatabase(databaseOf(b.tenantId())).getCollection("expenses");
        Instant now = Instant.now();
        colA.insertOne(trashedRaw("old", now.minus(Duration.ofDays(31))));
        colA.insertOne(trashedRaw("recent", now.minus(Duration.ofDays(5))));
        colB.insertOne(trashedRaw("b-old", now.minus(Duration.ofDays(45))));

        // Expired items are hidden immediately, even before the job runs; the recent one shows 25 days left.
        trashList(a).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].description").value("recent")).andExpect(jsonPath("$.data[0].daysRemaining").value(25));

        long marked = purgeService.purgeAllTenants();
        assertThat(marked).isGreaterThanOrEqualTo(2);
        assertThat(TenantContext.current()).isEmpty(); // job always clears the tenant context

        assertThat(colA.countDocuments(new Document("description", "old").append("isDeleted", true))).isEqualTo(1);
        assertThat(colA.countDocuments(new Document("description", "recent").append("isDeleted", false))).isEqualTo(1);
        assertThat(colB.countDocuments(new Document("description", "b-old").append("isDeleted", true))).isEqualTo(1);
        assertThat(colA.countDocuments()).isEqualTo(2); // nothing physically removed
        trashList(a).andExpect(jsonPath("$.data.length()").value(1));
    }

    private static Document trashedRaw(String description, Instant trashedAt) {
        return new Document("description", description).append("amount", Decimal128.parse("9.00")).append("expenseDate", "2026-01-15")
                .append("createdAt", new Date()).append("updatedAt", new Date()).append("createdBy", "seed")
                .append("isTrashed", true).append("trashedAt", Date.from(trashedAt)).append("isDeleted", false);
    }

    @Test
    void trashIsIsolatedPerTenant() throws Exception {
        Account a = registerAndLogin("a");
        Account b = registerAndLogin("b");
        String bId = createExpenseId(b, "B trashed", "5.00");
        deleteExpense(b.token(), b.tenantId(), bId).andExpect(status().isOk());

        trashList(a).andExpect(jsonPath("$.data.length()").value(0));
        call(post("/api/expenses/" + bId + "/restore"), a).andExpect(status().isNotFound());
        call(delete("/api/expenses/trash/" + bId), a).andExpect(status().isNotFound());
        mvc.perform(get("/api/expenses/trash").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", b.tenantId()))
                .andExpect(status().isForbidden());
        assertThat(rawDoc(b.tenantId(), bId).getBoolean("isDeleted")).isFalse();
        trashList(b).andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void clearAllGoesToTrashAndCanBeRestored() throws Exception {
        Account a = registerAndLogin("a");
        String id = createExpenseId(a, "One", "1.00");
        createExpenseId(a, "Two", "2.00");
        call(delete("/api/expenses"), a).andExpect(status().isOk()).andExpect(jsonPath("$.data.trashedCount").value(2));
        summary(a).andExpect(jsonPath("$.data.totalTransactions").value(0));
        trashList(a).andExpect(jsonPath("$.data.length()").value(2));
        call(post("/api/expenses/" + id + "/restore"), a).andExpect(status().isOk());
        summary(a).andExpect(jsonPath("$.data.totalTransactions").value(1));
    }

    @Test
    void clearAllAndTrashAreScopedToExpenseType() throws Exception {
        Account a = registerAndLogin("a");
        String dailyId = createExpenseId(a, "Daily", "12.00");
        String dietBody = mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + a.token())
                        .header("X-Tenant-ID", a.tenantId()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Diet\",\"amount\":30.00,\"expenseType\":\"DIET\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String dietId = JsonPath.read(dietBody, "$.data.id");

        call(delete("/api/expenses").param("type", "DIET"), a).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trashedCount").value(1));
        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(dailyId));
        listExpenses(a.token(), a.tenantId(), "?type=DIET").andExpect(jsonPath("$.data.length()").value(0));
        trashList(a).andExpect(jsonPath("$.data.length()").value(0));
        trashList(a, "?type=DIET").andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(dietId));

        call(post("/api/expenses/" + dietId + "/restore"), a).andExpect(status().isNotFound());
        call(post("/api/expenses/" + dietId + "/restore").param("type", "DIET"), a).andExpect(status().isOk());
        listExpenses(a.token(), a.tenantId(), "?type=DIET").andExpect(jsonPath("$.data.length()").value(1));
    }
}
