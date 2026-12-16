package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * An address the customer saved in the authentication-service, with the id that create_order
 * accepts as addressId.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record SavedAddressView(
        Long id,
        String label,
        String street,
        String number,
        String complement,
        String city,
        String state,
        String zipCode,
        String country,
        boolean isDefault) {

    public AddressView toAddress() {
        return new AddressView(street, number, complement, city, state, zipCode, country);
    }
}
