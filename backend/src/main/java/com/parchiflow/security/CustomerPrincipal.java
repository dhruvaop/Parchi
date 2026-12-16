package com.parchiflow.security;

/** Signed-in customer. No shop id: customer tokens must not be usable as a shopkeeper principal. */
public record CustomerPrincipal(long userId, String role) {}
