package com.example.finance.common;

public class AuthenticationFailedException extends RuntimeException {
    public AuthenticationFailedException() { super("Invalid email or password"); }
}