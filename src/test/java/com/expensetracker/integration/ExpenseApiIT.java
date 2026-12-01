package com.expensetracker.integration;

import com.expensetracker.support.AbstractIntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Date;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExpenseApiIT extends AbstractIntegrationTest {

    @Autowired Clock clock;

    @Test
    void expenseDateIsAssignedByBackendAndClientDateIsIgnored() throws Exception {
        Account a = registerAndLogin("a");
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Office Lunch\",\"amount\":250.00,\"expenseDate\":\"2001-01-01\",\"createdBy\":\"hacker\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.expenseDate").value(LocalDate.now(clock).toString()))
                .andExpect(jsonPath("$.data.amount").value(250.00));
        assertThat(rawExpenseCount(a.tenantId())).isEqualTo(1);
    }

    @Test
    void addingWhileViewingAnotherMonthStillStoresTodayInCurrentMonth() throws Exception {
        Account a = registerAndLogin("a");
        String previous = YearMonth.now(clock).minusMonths(1).toString();
        // (the POST has no notion of the viewed month)
        addExpense(a.token(), a.tenantId(), "Today's lunch", "12.50").andExpect(status().isCreated());

        listExpenses(a.token(), a.tenantId(), "?month=" + previous).andExpect(jsonPath("$.data.length()").value(0));
        listExpenses(a.token(), a.tenantId(), "?month=" + YearMonth.now(clock)).andExpect(jsonPath("$.data.length()").value(1));
        listExpenses(a.token(), a.tenantId(), "").andExpect(jsonPath("$.data.length()").value(1)); // default = current month
    }

    @Test
    void monthlyRangeQueriesAreHalfOpenSortedAndSummedOnTheServer() throws Exception {
        Account a = registerAndLogin("a");
        var expenses = mongoClient.getDatabase(databaseOf(a.tenantId())).getCollection("expenses");
        insertRaw(expenses, "2025-10-31", "10.00", 1);
        insertRaw(expenses, "2025-11-01", "20.10", 2);
        insertRaw(expenses, "2025-11-30", "30.20", 3);
        insertRaw(expenses, "2025-12-01", "40.00", 4);

        listExpenses(a.token(), a.tenantId(), "?month=2025-11").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].expenseDate").value("2025-11-30")) // newest first
                .andExpect(jsonPath("$.data[1].expenseDate").value("2025-11-01"));
        mvc.perform(get("/api/expenses/summary?month=2025-11").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(jsonPath("$.data.month").value("2025-11"))
                .andExpect(jsonPath("$.data.totalAmount").value(50.30))
                .andExpect(jsonPath("$.data.totalTransactions").value(2));
        mvc.perform(get("/api/expenses/summary?month=2025-12").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(jsonPath("$.data.totalAmount").value(40.00)).andExpect(jsonPath("$.data.totalTransactions").value(1));
        mvc.perform(get("/api/expenses/summary?month=2024-01").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(jsonPath("$.data.totalAmount").value(0)).andExpect(jsonPath("$.data.totalTransactions").value(0));
    }

    private static void insertRaw(com.mongodb.client.MongoCollection<Document> c, String date, String amount, int seq) {
        c.insertOne(new Document("description", "seed " + seq).append("amount", Decimal128.parse(amount))
                .append("expenseDate", date).append("createdAt", Date.from(Instant.parse("2025-01-01T00:00:0" + seq + "Z")))
                .append("updatedAt", new Date()).append("createdBy", "seed"));
    }

    @Test
    void invalidInputIsRejectedWithFieldErrorsAndNoStackTrace() throws Exception {
        Account a = registerAndLogin("a");
        addExpense(a.token(), a.tenantId(), "", "10").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.description").exists());
        addExpense(a.token(), a.tenantId(), "neg", "-5").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.amount").exists());
        addExpense(a.token(), a.tenantId(), "three decimals", "1.234").andExpect(status().isBadRequest());
        addExpense(a.token(), a.tenantId(), "zero", "0").andExpect(status().isBadRequest());
        listExpenses(a.token(), a.tenantId(), "?month=2026-13").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_MONTH"));
        listExpenses(a.token(), a.tenantId(), "?month=abc").andExpect(status().isBadRequest());
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId())
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.stackTrace").doesNotExist());
        assertThat(rawExpenseCount(a.tenantId())).isZero();
    }

    @Test
    void detailAndDeleteWork() throws Exception {
        Account a = registerAndLogin("a");
        String id = createExpenseId(a, "Coffee", "3.00");
        mvc.perform(get("/api/expenses/" + id).header("Authorization", "Bearer " + a.token()).header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.description").value("Coffee"));
        deleteExpense(a.token(), a.tenantId(), id).andExpect(status().isOk());
        deleteExpense(a.token(), a.tenantId(), id).andExpect(status().isNotFound());
        deleteExpense(a.token(), a.tenantId(), "not-an-object-id").andExpect(status().isNotFound());
    }
}
