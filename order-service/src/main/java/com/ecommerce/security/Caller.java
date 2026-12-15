package com.ecommerce.security;

import com.ecommerce.entity.Order;
import io.quarkus.security.identity.SecurityIdentity;
import org.eclipse.microprofile.jwt.JsonWebToken;

/**
 * Who is calling: the token subject, which is the same for every token of a user, and whether the
 * caller is an administrator. An order or a cart belongs to the subject that created it.
 */
public record Caller(String subject, boolean admin) {

    private static final String ADMIN_ROLE = "ADMIN";

    public static Caller from(SecurityIdentity identity) {
        String subject = identity.getPrincipal() instanceof JsonWebToken token && token.getSubject() != null
                ? token.getSubject()
                : identity.getPrincipal().getName();
        return new Caller(subject, identity.hasRole(ADMIN_ROLE));
    }

    public boolean owns(String ownerSubject) {
        return admin || (subject != null && subject.equals(ownerSubject));
    }

    public boolean canAccess(Order order) {
        return owns(order.ownerSubject);
    }
}
