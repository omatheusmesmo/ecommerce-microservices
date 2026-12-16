package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The caller's own profile as the authentication-service returns it.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProfileView(Long id, String email, String fullName, String role) {}
