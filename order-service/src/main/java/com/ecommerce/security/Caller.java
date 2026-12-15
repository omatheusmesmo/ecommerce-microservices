package com.ecommerce.security;

import com.ecommerce.entity.Order;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Who is calling: the token subject, which is the same for every token of a user, and whether the
 * caller is an administrator. An order belongs to the subject that placed it.
 */
public record Caller(String subject, boolean admin) {

    private static final String ADMIN_ROLE = "ADMIN";

    public static Caller from(SecurityIdentity identity) {
        return new Caller(identity.getPrincipal().getName(), identity.hasRole(ADMIN_ROLE));
    }

    public boolean canAccess(Order order) {
        return admin || (subject != null && subject.equals(order.ownerSubject));
    }
}
