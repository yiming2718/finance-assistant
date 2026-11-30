// AuthController.java
package com.example.finance.auth;

import com.example.finance.auth.dto.*;
//import com.example.finance.security.CurrentUserId;
import com.example.finance.security.TokenResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) { this.authService = authService; }

    @PostMapping("/auth/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest req) {
        return ResponseEntity.status(201).body(authService.register(req));
    }

    @PostMapping("/auth/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return authService.login(req);
    }

   /* @GetMapping("/me")
    public UserResponse me(@CurrentUserId Long userId) {
        return authService.me(userId);
    }*/
}