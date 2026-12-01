package com.expensetracker.controller;

import com.expensetracker.dto.ApiResponse;
import com.expensetracker.dto.LoginRequest;
import com.expensetracker.dto.LoginResponse;
import com.expensetracker.dto.MeResponse;
import com.expensetracker.dto.RegisterRequest;
import com.expensetracker.dto.RegisterResponse;
import com.expensetracker.dto.SelectTenantRequest;
import com.expensetracker.dto.TenantMembershipDto;
import com.expensetracker.security.AuthCookieService;
import com.expensetracker.security.AuthenticatedUser;
import com.expensetracker.security.JwtService;
import com.expensetracker.service.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final JwtService jwtService;
    private final AuthCookieService cookieService;

    public AuthController(AuthService authService, JwtService jwtService, AuthCookieService cookieService) {
        this.authService = authService;
        this.jwtService = jwtService;
        this.cookieService = cookieService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<RegisterResponse>> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Registration successful. You can now sign in.", authService.register(request)));
    }

    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        LoginResponse result = authService.login(request);
        cookieService.write(response, result.accessToken(), jwtService.getExpiration());
        return ApiResponse.ok("Login successful", result);
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletResponse response) {
        cookieService.clear(response);
        return ApiResponse.ok("Logged out", null);
    }

    @GetMapping("/me")
    public ApiResponse<MeResponse> me(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(authService.me(user));
    }

    @GetMapping("/tenants")
    public ApiResponse<List<TenantMembershipDto>> tenants(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(authService.tenants(user));
    }

    @PostMapping("/select-tenant")
    public ApiResponse<TenantMembershipDto> selectTenant(@AuthenticationPrincipal AuthenticatedUser user,
                                                         @Valid @RequestBody SelectTenantRequest request) {
        return ApiResponse.ok(authService.selectTenant(user, request.tenantId()));
    }
}
