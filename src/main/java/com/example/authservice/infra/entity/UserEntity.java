package com.example.authservice.infra.entity;

import com.example.authservice.domain.model.User;
import com.example.authservice.domain.model.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserEntity() {
        // for JPA
    }

    public static UserEntity fromDomain(User user) {
        UserEntity e = new UserEntity();
        e.id = user.id();
        e.email = user.email();
        e.password = user.password();
        e.status = user.status();
        e.createdAt = user.createdAt();
        return e;
    }

    public User toDomain() {
        return new User(id, email, password, status, createdAt);
    }
}
