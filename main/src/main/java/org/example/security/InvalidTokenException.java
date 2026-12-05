package org.example.security;

public class InvalidTokenException extends RuntimeException {
    public InvalidTokenException() {
        super("Недействительный токен");
    }
}
