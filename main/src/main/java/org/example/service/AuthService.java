package org.example.service;

import org.example.exception.UnauthorizedException;
import org.example.model.User;
import org.example.repository.UserRepository;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final AuthenticationProvider authenticationProvider;
    private final UserRepository userRepository;
    private final UserService userService;
    private final TokenService tokenService;

    public AuthService(AuthenticationProvider authenticationProvider,
                       UserRepository userRepository,
                       UserService userService,
                       TokenService tokenService) {
        this.authenticationProvider = authenticationProvider;
        this.userRepository = userRepository;
        this.userService = userService;
        this.tokenService = tokenService;
    }

    @Transactional
    public TokenService.TokenPair login(String username, String password, String deviceId) {
        try {
            authenticationProvider.authenticate(
                    new UsernamePasswordAuthenticationToken(username.trim(), password));
        } catch (AuthenticationException e) {
            throw new UnauthorizedException("Неверное имя пользователя или пароль");
        }
        User user = userRepository.findByUsername(username.trim())
                .orElseThrow(() -> new UnauthorizedException("Неверное имя пользователя или пароль"));
        return tokenService.issuePair(user, deviceId);
    }

    @Transactional
    public TokenService.TokenPair register(User user, String rawPassword, String deviceId) {
        User created = userService.register(user, rawPassword);
        return tokenService.issuePair(created, deviceId);
    }
}
