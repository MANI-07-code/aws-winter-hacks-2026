package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.ChangePasswordRequest;
import com.mani.sheltertrust.dto.request.LoginRequest;
import com.mani.sheltertrust.dto.response.AppUserResponse;
import com.mani.sheltertrust.dto.response.LoginResponse;
import com.mani.sheltertrust.security.AuthenticationService;
import com.mani.sheltertrust.security.LoginRateLimiter;
import com.mani.sheltertrust.security.JwtService;
import com.mani.sheltertrust.service.AppUsersService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AuthController {
    private final AuthenticationService authentication;
    private final AppUsersService users;
    private final LoginRateLimiter rateLimiter;

    public AuthController(AuthenticationService authentication, AppUsersService users, LoginRateLimiter rateLimiter) {
        this.authentication = authentication;
        this.users = users;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    @Operation(summary = "Exchange provisioned credentials for a Bearer token")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        LoginResponse result = rateLimiter.check(request.email(), http.getRemoteAddr(),
                () -> authentication.login(request));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Jwt principal,
                                               @Valid @RequestBody ChangePasswordRequest request,
                                               HttpServletRequest http) {
        var userId = Actor.id(principal);
        rateLimiter.check("password:" + userId, http.getRemoteAddr(), () -> {
            authentication.changePassword(userId, JwtService.credentialVersion(principal), request);
            return null;
        });
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/me")
    @Operation(summary = "Read your own profile", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<AppUserResponse> me(@AuthenticationPrincipal Jwt principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(users.getUserById(Actor.id(principal)));
    }
}
