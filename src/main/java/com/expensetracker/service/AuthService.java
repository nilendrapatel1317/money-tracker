package com.expensetracker.service;

import com.expensetracker.dto.LoginRequest;
import com.expensetracker.dto.LoginResponse;
import com.expensetracker.dto.MeResponse;
import com.expensetracker.dto.RegisterRequest;
import com.expensetracker.dto.RegisterResponse;
import com.expensetracker.dto.TenantMembershipDto;
import com.expensetracker.dto.UserDto;
import com.expensetracker.entity.Tenant;
import com.expensetracker.entity.TenantStatus;
import com.expensetracker.entity.User;
import com.expensetracker.exception.ApiException;
import com.expensetracker.repository.master.UserRepository;
import com.expensetracker.security.AuthenticatedUser;
import com.expensetracker.security.JwtService;
import com.expensetracker.tenant.TenantInfo;
import com.expensetracker.tenant.TenantRegistryService;
import com.expensetracker.tenant.TenantResolver;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TenantProvisioningService provisioningService;
    private final TenantRegistryService registryService;
    private final TenantResolver tenantResolver;
    private final Clock clock;
    /** Used to keep login timing similar whether or not the email exists. */
    private final String dummyHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       TenantProvisioningService provisioningService, TenantRegistryService registryService,
                       TenantResolver tenantResolver, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.provisioningService = provisioningService;
        this.registryService = registryService;
        this.tenantResolver = tenantResolver;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    public RegisterResponse register(RegisterRequest req) {
        String email = normalise(req.email());
        if (userRepository.existsByEmail(email)) {
            throw ApiException.conflict("An account with this email already exists.");
        }
        User user;
        try {
            user = userRepository.save(new User(req.fullName().trim(), email,
                    passwordEncoder.encode(req.password()), clock.instant()));
        } catch (DuplicateKeyException ex) {
            throw ApiException.conflict("An account with this email already exists.");
        }

        Tenant tenant;
        try {
            tenant = provisioningService.createRecords(user, user.getFullName());
        } catch (RuntimeException ex) {
            log.error("Registration aborted for user {}; removing user record", user.getId(), ex);
            userRepository.delete(user); // compensating cleanup of registry data only
            throw ex;
        }
        // May throw 503 after marking the tenant FAILED: the account stays so the user can retry provisioning.
        tenant = provisioningService.provision(tenant);
        return new RegisterResponse(toDto(user), toMembership(tenant, com.expensetracker.entity.Role.TENANT_ADMIN));
    }

    public LoginResponse login(LoginRequest req) {
        User user = userRepository.findByEmail(normalise(req.email())).orElse(null);
        boolean matches = passwordEncoder.matches(req.password(), user != null ? user.getPasswordHash() : dummyHash);
        if (user == null || !matches || !user.isEnabled()) {
            throw ApiException.unauthorized("Invalid email or password.");
        }
        List<TenantMembershipDto> tenants = registryService.listTenantsForUser(user.getId());
        // There is no workspace UI: if this user's database setup failed earlier, quietly retry it at login.
        for (TenantMembershipDto t : tenants) {
            if (t.status() == TenantStatus.FAILED) {
                try {
                    provisioningService.retry(t.tenantId(), user.getId());
                } catch (ApiException ex) {
                    log.warn("Auto-retry of provisioning failed for tenant {}", t.tenantId());
                }
            }
        }
        tenants = registryService.listTenantsForUser(user.getId());
        TenantMembershipDto selected = tenants.stream().filter(t -> t.status() == TenantStatus.ACTIVE).findFirst().orElse(null);
        return new LoginResponse(toDto(user), jwtService.generateToken(user), tenants, selected);
    }

    public MeResponse me(AuthenticatedUser principal) {
        User user = requireUser(principal.userId());
        return new MeResponse(toDto(user), registryService.listTenantsForUser(user.getId()));
    }

    public List<TenantMembershipDto> tenants(AuthenticatedUser principal) {
        return registryService.listTenantsForUser(principal.userId());
    }

    /** Validates (JWT identity + membership + ACTIVE status) exactly like every tenant request does. */
    public TenantMembershipDto selectTenant(AuthenticatedUser principal, String tenantId) {
        TenantInfo info = tenantResolver.resolve(principal, tenantId);
        return new TenantMembershipDto(info.tenantId(), info.tenantName(), info.role(), TenantStatus.ACTIVE);
    }

    private User requireUser(String userId) {
        return userRepository.findById(userId).filter(User::isEnabled)
                .orElseThrow(() -> ApiException.unauthorized("Authentication is required or your session has expired."));
    }

    private static String normalise(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static UserDto toDto(User u) {
        return new UserDto(u.getId(), u.getFullName(), u.getEmail());
    }

    private static TenantMembershipDto toMembership(Tenant t, com.expensetracker.entity.Role role) {
        return new TenantMembershipDto(t.getTenantId(), t.getTenantName(), role, t.getStatus());
    }
}
