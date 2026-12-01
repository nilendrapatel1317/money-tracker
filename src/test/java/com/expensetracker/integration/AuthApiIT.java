package com.expensetracker.integration;

import com.expensetracker.support.AbstractIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiIT extends AbstractIntegrationTest {

    @Test
    void registrationCreatesUserTenantAdminMembershipAndDedicatedDatabase() throws Exception {
        Account a = registerAndLogin("reg");
        var tenant = tenantRepository.findByTenantId(a.tenantId()).orElseThrow();
        assertThat(tenant.getStatus().name()).isEqualTo("ACTIVE");
        assertThat(tenant.getDatabaseName()).startsWith("expense_tenant_").isNotEqualTo("expense_master_it");
        var names = new java.util.ArrayList<String>();
        mongoClient.listDatabaseNames().into(names);
        assertThat(names).contains(tenant.getDatabaseName());
        var indexes = new java.util.ArrayList<String>();
        mongoClient.getDatabase(tenant.getDatabaseName()).getCollection("expenses").listIndexes()
                .forEach(d -> indexes.add(d.getString("name")));
        assertThat(indexes).contains("idx_expenseDate_createdAt", "idx_createdBy");

        mvc.perform(get("/api/auth/tenants").header("Authorization", "Bearer " + a.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].role").value("TENANT_ADMIN"))
                .andExpect(jsonPath("$.data[0].databaseName").doesNotExist()); // never exposed
    }

    @Test
    void passwordsAreStoredAsBcryptHashesAndEmailsAreUnique() throws Exception {
        Account a = registerAndLogin("pw");
        var hash = mongoClient.getDatabase("expense_master_it").getCollection("users")
                .find(new org.bson.Document("email", a.email())).first().getString("passwordHash");
        assertThat(hash).startsWith("$2").doesNotContain("Password123");

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Dup\",\"email\":\"" + a.email().toUpperCase() + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void registrationValidatesInput() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"\",\"email\":\"nope\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.fullName").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameGenericError() throws Exception {
        Account a = registerAndLogin("login");
        String wrong = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + a.email() + "\",\"password\":\"WrongPass999\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknown = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ghost@test.com\",\"password\":\"WrongPass999\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(wrong, "$.message")).isEqualTo(JsonPath.<String>read(unknown, "$.message"));
    }

    @Test
    void loginSetsHardenedCookieAndSingleTenantIsAutoSelected() throws Exception {
        Account a = registerAndLogin("cookie");
        MvcResult res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + a.email() + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selectedTenant.tenantId").value(a.tenantId()))
                .andReturn();
        String setCookie = res.getResponse().getHeaders("Set-Cookie").stream().filter(c -> c.startsWith("ET_AUTH=")).findFirst().orElseThrow();
        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Strict").contains("Path=/");
    }

    @Test
    void tenantIsNamedAfterTheUserAndCannotSelectSomeoneElsesTenant() throws Exception {
        Account a = registerAndLogin("multi");
        Account other = registerAndLogin("other");
        assertThat(tenantRepository.findByTenantId(a.tenantId()).orElseThrow().getTenantName()).isEqualTo("multi User");

        mvc.perform(post("/api/auth/select-tenant").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + a.token()).content("{\"tenantId\":\"" + a.tenantId() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.tenantName").value("multi User"));
        mvc.perform(post("/api/auth/select-tenant").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + a.token()).content("{\"tenantId\":\"" + other.tenantId() + "\"}"))
                .andExpect(status().isForbidden());
        // the old workspace-management endpoints no longer exist
        mvc.perform(post("/api/auth/tenants").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + a.token()).content("{\"tenantName\":\"Second\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void cookieAuthenticatedWritesRequireCsrfToken() throws Exception {
        Account a = registerAndLogin("csrf");
        Cookie auth = new Cookie("ET_AUTH", a.token());
        String body = "{\"description\":\"via cookie\",\"amount\":5.00}";

        // cookie only -> blocked (a forged cross-site request would look exactly like this)
        mvc.perform(post("/api/expenses").cookie(auth).header("X-Tenant-ID", a.tenantId())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        assertThat(rawExpenseCount(a.tenantId())).isZero();

        // cookie + matching CSRF cookie/header -> allowed
        mvc.perform(post("/api/expenses").cookie(auth, new Cookie("XSRF-TOKEN", "t0ken")).header("X-XSRF-TOKEN", "t0ken")
                .header("X-Tenant-ID", a.tenantId()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        // REGRESSION: an authenticated request must never clear/rotate the XSRF cookie, otherwise the second write fails
        MvcResult read = mvc.perform(get("/api/expenses").cookie(auth, new Cookie("XSRF-TOKEN", "t0ken")).header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isOk()).andReturn();
        assertThat(read.getResponse().getHeaders("Set-Cookie")).noneMatch(c -> c.startsWith("XSRF-TOKEN=;") || c.contains("Max-Age=0") && c.startsWith("XSRF-TOKEN"));
        String id = JsonPath.read(mvc.perform(get("/api/expenses").cookie(auth).header("X-Tenant-ID", a.tenantId()))
                .andReturn().getResponse().getContentAsString(), "$.data[0].id");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/expenses/" + id)
                .cookie(auth, new Cookie("XSRF-TOKEN", "t0ken")).header("X-XSRF-TOKEN", "t0ken").header("X-Tenant-ID", a.tenantId()))
                .andExpect(status().isOk());
        // cookie reads work without CSRF
        mvc.perform(get("/api/expenses").cookie(auth).header("X-Tenant-ID", a.tenantId())).andExpect(status().isOk());
        // the server hands out the XSRF cookie on ordinary responses
        MvcResult page = mvc.perform(get("/login.html")).andReturn();
        assertThat(page.getResponse().getHeaders("Set-Cookie")).anyMatch(c -> c.startsWith("XSRF-TOKEN="));
    }

    @Test
    void logoutClearsCookieAndProtectedAuthEndpointsNeedAuthentication() throws Exception {
        // logout is a state-changing request, so it is CSRF-protected like the rest (browsers always hold the XSRF cookie)
        mvc.perform(post("/api/auth/logout")).andExpect(status().isForbidden());
        MvcResult res = mvc.perform(post("/api/auth/logout").cookie(new Cookie("XSRF-TOKEN", "t")).header("X-XSRF-TOKEN", "t"))
                .andExpect(status().isOk()).andReturn();
        assertThat(res.getResponse().getHeader("Set-Cookie")).contains("ET_AUTH=").contains("Max-Age=0");
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/tenants")).andExpect(status().isUnauthorized());
        Account a = registerAndLogin("me");
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + a.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.user.email").value(a.email()))
                .andExpect(jsonPath("$.data.user.passwordHash").doesNotExist());
    }

    @Test
    void staticPagesAreServedWithSecurityHeaders() throws Exception {
        for (String page : new String[]{"/", "/index.html", "/login.html", "/register.html", "/css/style.css", "/js/app.js"}) {
            mvc.perform(get(page)).andExpect(status().isOk());
        }
        mvc.perform(get("/login.html"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Content-Security-Policy",
                        org.hamcrest.Matchers.containsString("script-src 'self'")));
    }
}
