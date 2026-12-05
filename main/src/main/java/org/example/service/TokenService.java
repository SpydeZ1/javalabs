package org.example.service;

import org.example.exception.UnauthorizedException;
import org.example.model.SessionStatus;
import org.example.model.User;
import org.example.model.UserSession;
import org.example.model.UserStatus;
import org.example.repository.UserRepository;
import org.example.repository.UserSessionRepository;
import org.example.security.InvalidTokenException;
import org.example.security.IssuedToken;
import org.example.security.JwtService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class TokenService {

    private static final String REFRESH_REJECTED = "Недействительный refresh-токен";

    private final JwtService jwtService;
    private final UserSessionRepository sessionRepository;
    private final UserRepository userRepository;

    public TokenService(JwtService jwtService,
                        UserSessionRepository sessionRepository,
                        UserRepository userRepository) {
        this.jwtService = jwtService;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
    }

    public record TokenPair(String accessToken, String refreshToken) {
    }

    @Transactional
    public TokenPair issuePair(User user, String deviceId) {
        return createSession(user.getUsername(), normalizeDeviceId(deviceId));
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public TokenPair refresh(String refreshToken) {
        String subject;
        try {
            subject = jwtService.parseRefreshToken(refreshToken);
        } catch (InvalidTokenException e) {
            throw new UnauthorizedException(REFRESH_REJECTED);
        }

        UserSession session = sessionRepository.findByRefreshToken(refreshToken)
                .orElseThrow(() -> new UnauthorizedException(REFRESH_REJECTED));
        Instant now = Instant.now();

        if (session.getStatus() == SessionStatus.USED && session.getRefreshTokenExpiry().isAfter(now)) {
            session.setStatus(SessionStatus.REVOKED);
            sessionRepository.saveAndFlush(session);
            throw new UnauthorizedException(REFRESH_REJECTED);
        }
        if (session.getStatus() != SessionStatus.ACTIVE
                || !session.getRefreshTokenExpiry().isAfter(now)
                || !session.getUsername().equals(subject)) {
            throw new UnauthorizedException(REFRESH_REJECTED);
        }

        User user = userRepository.findByUsername(session.getUsername())
                .filter(found -> found.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new UnauthorizedException(REFRESH_REJECTED));

        session.setStatus(SessionStatus.USED);
        TokenPair pair = createSession(user.getUsername(), session.getDeviceId());
        sessionRepository.flush();
        return pair;
    }

    private TokenPair createSession(String username, String deviceId) {
        IssuedToken access = jwtService.createAccessToken(username);
        IssuedToken refresh = jwtService.createRefreshToken(username);

        UserSession session = new UserSession();
        session.setUsername(username);
        session.setDeviceId(deviceId);
        session.setAccessToken(access.value());
        session.setRefreshToken(refresh.value());
        session.setAccessTokenExpiry(access.expiry());
        session.setRefreshTokenExpiry(refresh.expiry());
        session.setStatus(SessionStatus.ACTIVE);
        sessionRepository.saveAndFlush(session);
        return new TokenPair(access.value(), refresh.value());
    }

    private static String normalizeDeviceId(String deviceId) {
        return deviceId == null || deviceId.isBlank() ? null : deviceId.trim();
    }
}
