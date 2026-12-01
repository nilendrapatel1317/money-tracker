package com.expensetracker.support;

import com.expensetracker.entity.Tenant;
import com.expensetracker.repository.master.TenantRepository;
import com.jayway.jsonpath.JsonPath;
import com.mongodb.client.MongoClient;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Boots the full application against a REAL MongoDB (Testcontainers, mongo:7). Everything goes through the
 * real security filter chain, tenant filter, routing factory and repositories.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    static final GenericContainer<?> MONGO = new GenericContainer<>("mongo:7")
            .withExposedPorts(27017)
            .waitingFor(Wait.forLogMessage(".*[Ww]aiting for connections.*\\n", 1));

    static {
        MONGO.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.mongo.uri", () -> "mongodb://" + MONGO.getHost() + ":" + MONGO.getMappedPort(27017));
        registry.add("app.mongo.master-database", () -> "expense_master_it");
        registry.add("app.jwt.secret", () -> "integration-test-secret-integration-test-secret");
        registry.add("app.cookie.secure", () -> "false");
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected MongoClient mongoClient;
    @Autowired protected TenantRepository tenantRepository;

    /** A registered, logged-in account with its own freshly provisioned tenant. */
    public record Account(String email, String token, String tenantId) {
    }

    protected Account registerAndLogin(String label) throws Exception {
        String email = label + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        MvcResult reg = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + label + " User\",\"email\":\"" + email
                                + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        String tenantId = JsonPath.read(reg.getResponse().getContentAsString(), "$.data.tenant.tenantId");
        return new Account(email, login(email), tenantId);
    }

    protected String login(String email) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk()).andReturn();
        return JsonPath.read(res.getResponse().getContentAsString(), "$.data.accessToken");
    }

    protected ResultActions addExpense(String token, String tenantId, String description, String amount) throws Exception {
        return mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + token).header("X-Tenant-ID", tenantId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"description\":\"" + description + "\",\"amount\":" + amount + "}"));
    }

    protected ResultActions listExpenses(String token, String tenantId, String monthQuery) throws Exception {
        return mvc.perform(get("/api/expenses" + monthQuery).header("Authorization", "Bearer " + token).header("X-Tenant-ID", tenantId));
    }

    protected ResultActions deleteExpense(String token, String tenantId, String id) throws Exception {
        return mvc.perform(delete("/api/expenses/" + id).header("Authorization", "Bearer " + token).header("X-Tenant-ID", tenantId));
    }

    protected String createExpenseId(Account a, String description, String amount) throws Exception {
        String body = addExpense(a.token(), a.tenantId(), description, amount).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    protected String databaseOf(String tenantId) {
        return tenantRepository.findByTenantId(tenantId).map(Tenant::getDatabaseName).orElseThrow();
    }

    /** Counts documents DIRECTLY in MongoDB (bypassing the application) to prove physical isolation. */
    protected long rawExpenseCount(String tenantId) {
        return mongoClient.getDatabase(databaseOf(tenantId)).getCollection("expenses").countDocuments();
    }

    protected long rawCount(String tenantId, org.bson.Document filter) {
        return mongoClient.getDatabase(databaseOf(tenantId)).getCollection("expenses").countDocuments(filter);
    }

    protected org.bson.Document rawDoc(String tenantId, String expenseId) {
        return mongoClient.getDatabase(databaseOf(tenantId)).getCollection("expenses")
                .find(new org.bson.Document("_id", new org.bson.types.ObjectId(expenseId))).first();
    }
}
