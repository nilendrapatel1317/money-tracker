package com.expensetracker.tenant;

import com.expensetracker.entity.Role;
import com.expensetracker.exception.ApiException;
import com.expensetracker.security.AuthenticatedUser;
import com.expensetracker.security.ErrorResponseWriter;
import jakarta.servlet.FilterChain;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** TEST 9 (unit part) + proof that rejected requests never bind a tenant context. */
class TenantFilterTest {

    private final TenantResolver resolver = mock(TenantResolver.class);
    private final ErrorResponseWriter writer = mock(ErrorResponseWriter.class);
    private final TenantFilter filter = new TenantFilter(resolver, writer);
    private final AuthenticatedUser user = new AuthenticatedUser("u1", "u1@test.com");

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority("ROLE_ACCOUNT"))));
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest request(String uri, String tenantHeader) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", uri);
        r.setRequestURI(uri);
        if (tenantHeader != null) r.addHeader(TenantFilter.TENANT_HEADER, tenantHeader);
        return r;
    }

    @Test
    void contextIsBoundDuringChainAndClearedAfterwards() throws Exception {
        when(resolver.resolve(user, "tenant_a")).thenReturn(new TenantInfo("tenant_a", "A", "expense_tenant_a", "u1", Role.TENANT_ADMIN));
        AtomicReference<String> seen = new AtomicReference<>();
        FilterChain chain = (req, res) -> seen.set(TenantContext.requireDatabaseName());

        filter.doFilter(request("/api/expenses", "tenant_a"), new MockHttpServletResponse(), chain);

        assertThat(seen.get()).isEqualTo("expense_tenant_a");
        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    void contextIsClearedEvenWhenTheChainThrows() {
        when(resolver.resolve(any(), anyString())).thenReturn(new TenantInfo("tenant_a", "A", "expense_tenant_a", "u1", Role.USER));
        FilterChain boom = (req, res) -> { throw new IllegalStateException("boom"); };

        assertThatThrownBy(() -> filter.doFilter(request("/api/expenses", "tenant_a"), new MockHttpServletResponse(), boom))
                .isInstanceOf(IllegalStateException.class);

        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    void secondRequestOnSameThreadDoesNotInheritPreviousTenant() throws Exception {
        when(resolver.resolve(user, "tenant_a")).thenReturn(new TenantInfo("tenant_a", "A", "expense_tenant_a", "u1", Role.USER));
        when(resolver.resolve(user, null)).thenThrow(ApiException.badRequest("TENANT_ID_MISSING", "missing"));
        AtomicReference<Boolean> chainRanForSecond = new AtomicReference<>(false);

        filter.doFilter(request("/api/expenses", "tenant_a"), new MockHttpServletResponse(), (q, s) -> { });
        filter.doFilter(request("/api/expenses", null), new MockHttpServletResponse(), (q, s) -> chainRanForSecond.set(true));

        assertThat(chainRanForSecond.get()).isFalse();   // rejected, chain not invoked
        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    void rejectedRequestNeverBindsContextAndNeverReachesTheChain() throws Exception {
        when(resolver.resolve(user, "tenant_b")).thenThrow(ApiException.forbidden("TENANT_ACCESS_DENIED", "denied"));
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("/api/expenses", "tenant_b"), response, chain);

        verify(chain, never()).doFilter(any(), any());
        verify(writer).write(eq(response), any(), eq(HttpStatus.FORBIDDEN), eq("TENANT_ACCESS_DENIED"), eq("denied"));
        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    void authRoutesAndStaticResourcesAreNotTenantScoped() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        filter.doFilter(request("/api/auth/me", null), new MockHttpServletResponse(), chain);
        filter.doFilter(request("/login.html", null), new MockHttpServletResponse(), chain);
        verify(resolver, never()).resolve(any(), any());
    }

    @Test
    void unauthenticatedRequestsPassThroughWithoutTenantContext() throws Exception {
        SecurityContextHolder.clearContext();
        AtomicReference<Boolean> ctxPresent = new AtomicReference<>();
        filter.doFilter(request("/api/expenses", "tenant_a"), new MockHttpServletResponse(),
                (q, s) -> ctxPresent.set(TenantContext.current().isPresent()));
        assertThat(ctxPresent.get()).isFalse();
        verify(resolver, never()).resolve(any(), any());
    }
}
