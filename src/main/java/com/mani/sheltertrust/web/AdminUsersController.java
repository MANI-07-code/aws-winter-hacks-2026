package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.RegisterUserRequest;
import com.mani.sheltertrust.dto.response.AppUserResponse;
import com.mani.sheltertrust.service.AppUsersService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUsersController {
    private final AppUsersService accounts;

    public AdminUsersController(AppUsersService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public ResponseEntity<List<AppUserResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.listUsers());
    }

    @PostMapping
    public ResponseEntity<AppUserResponse> register(@Valid @RequestBody RegisterUserRequest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(accounts.registerUser(request.toAccount()));
    }
}
