package com.mani.sheltertrust.web;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

final class Actor {
    private Actor() {
    }

    static UUID id(Jwt principal) {
        return UUID.fromString(principal.getSubject());
    }
}
