package org.example.controller;

import jakarta.validation.Valid;
import org.example.dto.LoginRequest;
import org.example.dto.RefreshRequest;
import org.example.dto.RegisterRequest;
import org.example.dto.TokenResponse;
import org.example.mapper.UserMapper;
import org.example.service.AuthService;
import org.example.service.TokenService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class TokenAuthController {

    private final AuthService authService;
    private final TokenService tokenService;

    public TokenAuthController(AuthService authService, TokenService tokenService) {
        this.authService = authService;
        this.tokenService = tokenService;
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return toResponse(authService.login(request.getUsername(), request.getPassword(), request.getDeviceId()));
    }

    @PostMapping("/register")
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        TokenService.TokenPair pair = authService.register(
                UserMapper.toEntity(request), request.getPassword(), request.getDeviceId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(pair));
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return toResponse(tokenService.refresh(request.getRefreshToken()));
    }

    private static TokenResponse toResponse(TokenService.TokenPair pair) {
        return new TokenResponse(pair.accessToken(), pair.refreshToken());
    }
}
