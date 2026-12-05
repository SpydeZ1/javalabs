package org.example.security;

import java.time.Instant;

public record IssuedToken(String value, Instant expiry) {
}
