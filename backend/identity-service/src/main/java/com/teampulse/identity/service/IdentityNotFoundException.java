package com.teampulse.identity.service;

public class IdentityNotFoundException extends RuntimeException {
    public IdentityNotFoundException() { super("Identity resource not found."); }
}
