package com.expensetracker.tenant;

import com.expensetracker.exception.ApiException;
import com.expensetracker.security.AuthenticatedUser;
import com.expensetracker.security.ErrorResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs after JWT authentication and before authorization. For every tenant-scoped API
 * (everything under /api/ except /api/auth/) it validates the tenant, binds the {@link TenantContext}
 * and GUARANTEES cleanup in {@code finally}.
 * <p>
 * Intentionally NOT a Spring bean: it is constructed inside the security configuration so the servlet
 * container does not also register it a second time outside the security chain.
 */
public class TenantFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Tenant-ID";
    private static final Logger log = LoggerFactory.getLogger(TenantFilter.class);

    private final TenantResolver tenantResolver;
    private final ErrorResponseWriter errorWriter;

    public TenantFilter(TenantResolver tenantResolver, ErrorResponseWriter errorWriter) {
        this.tenantResolver = tenantResolver;
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || path.startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (TenantContext.current().isPresent()) {
            // Should be impossible thanks to the finally below; defend against a leaked binding anyway.
            log.error("Stale tenant context found on thread at request start; clearing it");
            TenantContext.clear();
        }
        Authentication original = SecurityContextHolder.getContext().getAuthentication();
        try {
            if (original == null || !(original.getPrincipal() instanceof AuthenticatedUser user)) {
                // Unauthenticated: let the security chain answer 401. No tenant context is ever bound.
                chain.doFilter(request, response);
                return;
            }
            TenantInfo info;
            try {
                info = tenantResolver.resolve(user, request.getHeader(TENANT_HEADER));
            } catch (ApiException ex) {
                errorWriter.write(response, request, ex.getStatus(), ex.getCode(), ex.getMessage());
                return;
            }
            TenantContext.set(info);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + info.role().name()))));
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
