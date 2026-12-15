package com.ecommerce.entity;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "users")
@SequenceGenerator(name = "users_seq_gen", sequenceName = "users_seq", allocationSize = 50)
public class User extends PanacheEntity {

    @Column(nullable = false, unique = true, updatable = false)
    public UUID publicId = UUID.randomUUID();

    @NotBlank(message = "Email is required")
    @Email
    @Column(unique = true, updatable = false)
    public String email;

    @NotBlank(message = "Password is required")
    public String passwordHash;

    @NotBlank(message = "Full name is required")
    public String fullName;

    @Enumerated(EnumType.STRING)
    public Role role;

    public boolean active;
    public LocalDateTime createdAt = LocalDateTime.now();
}
