package com.expensetracker.auth;

import com.expensetracker.category.CategoryService;
import com.expensetracker.common.ConflictException;
import com.expensetracker.common.NotFoundException;
import com.expensetracker.fx.FxService;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final CategoryService categoryService;
    private final FxService fxService;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokenService,
            CategoryService categoryService, FxService fxService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.categoryService = categoryService;
        this.fxService = fxService;
    }

    @Transactional
    public AuthDtos.AuthResponse register(AuthDtos.RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("An account with this email already exists");
        }
        String currency = request.baseCurrency() == null ? "EUR" : fxService.requireSupported(request.baseCurrency());
        User user = users.save(new User(email, passwordEncoder.encode(request.password()),
                request.displayName().trim(), currency));
        categoryService.createDefaults(user);
        log.info("Registered user id={}", user.getId());
        return tokenService.issue(user);
    }

    @Transactional(readOnly = true)
    public AuthDtos.AuthResponse login(AuthDtos.LoginRequest request) {
        User user = users.findByEmailIgnoreCase(request.email().trim())
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
        return tokenService.issue(user);
    }

    @Transactional(readOnly = true)
    public AuthDtos.UserResponse me(Long userId) {
        return AuthDtos.UserResponse.from(get(userId));
    }

    public User get(Long userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("User not found"));
    }
}
