package com.parchiflow.security;

/** Authenticated principal, always resolved from the DB (never from client-supplied ids). */
public record AuthUser(long userId, long shopId, String role) {}
