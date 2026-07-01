package com.example.authservice.api.controller;

import com.example.authservice.api.dto.UserResponse;
import com.example.authservice.application.usecase.GetUserUseCase;
import com.example.authservice.domain.model.User;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Internal user lookup for service-to-service calls. Guarded by
 * {@link com.example.authservice.infra.security.ApiKeyAuthFilter}.
 */
@RestController
@RequestMapping("/users")
public class UserController {

    private final GetUserUseCase getUserUseCase;

    public UserController(GetUserUseCase getUserUseCase) {
        this.getUserUseCase = getUserUseCase;
    }

    @GetMapping("/{userId}")
    public ResponseEntity<UserResponse> getUser(@PathVariable UUID userId) {
        User user = getUserUseCase.execute(userId);
        return ResponseEntity.ok(UserResponse.from(user));
    }
}
