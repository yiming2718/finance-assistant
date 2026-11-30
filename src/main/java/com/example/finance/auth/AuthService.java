// AuthService.java
package com.example.finance.auth;

import com.example.finance.auth.dto.*;
import com.example.finance.common.*;
import com.example.finance.security.JwtService;
import com.example.finance.security.TokenResponse;
import com.example.finance.user.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyHash;   // 用來讓「查無此人」也花同樣的比對時間

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Transactional
    public UserResponse register(RegisterRequest req) {
        String email = normalize(req.email());
        if (users.existsByEmail(email)) {
            throw new ConflictException("Email already registered");
        }
        User saved = users.save(new User(email, passwordEncoder.encode(req.password())));
        return new UserResponse(saved.getId(), saved.getEmail());
    }

    public TokenResponse login(LoginRequest req) {
        Optional<User> user = users.findByEmail(normalize(req.email()));
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(req.password(), hash);

        if (user.isEmpty() || !passwordMatches) {
            throw new AuthenticationFailedException();   // 不區分「沒這個帳號」與「密碼錯」
        }
        return jwtService.issue(user.get().getId());
    }

    public UserResponse me(Long userId) {
        User user = users.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        return new UserResponse(user.getId(), user.getEmail());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}