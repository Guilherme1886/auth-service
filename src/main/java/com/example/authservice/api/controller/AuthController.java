package com.example.authservice.api.controller;

import com.example.authservice.api.dto.IntrospectRequest;
import com.example.authservice.api.dto.IntrospectResponse;
import com.example.authservice.api.dto.LoginRequest;
import com.example.authservice.api.dto.LogoutRequest;
import com.example.authservice.api.dto.RefreshRequest;
import com.example.authservice.api.dto.RegisterRequest;
import com.example.authservice.api.dto.TokenResponse;
import com.example.authservice.application.usecase.AuthTokens;
import com.example.authservice.application.usecase.IntrospectUseCase;
import com.example.authservice.application.usecase.IntrospectionResult;
import com.example.authservice.application.usecase.LoginUseCase;
import com.example.authservice.application.usecase.LogoutUseCase;
import com.example.authservice.application.usecase.RefreshUseCase;
import com.example.authservice.application.usecase.RegisterUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final RegisterUseCase registerUseCase;
    private final LoginUseCase loginUseCase;
    private final RefreshUseCase refreshUseCase;
    private final LogoutUseCase logoutUseCase;
    private final IntrospectUseCase introspectUseCase;

    public AuthController(RegisterUseCase registerUseCase,
                          LoginUseCase loginUseCase,
                          RefreshUseCase refreshUseCase,
                          LogoutUseCase logoutUseCase,
                          IntrospectUseCase introspectUseCase) {
        this.registerUseCase = registerUseCase;
        this.loginUseCase = loginUseCase;
        this.refreshUseCase = refreshUseCase;
        this.logoutUseCase = logoutUseCase;
        this.introspectUseCase = introspectUseCase;
    }

    @PostMapping("/register")
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthTokens tokens = registerUseCase.execute(request.email(), request.password());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(TokenResponse.bearer(tokens.accessToken(), tokens.refreshToken()));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthTokens tokens = loginUseCase.execute(request.email(), request.password());
        return ResponseEntity.ok(TokenResponse.bearer(tokens.accessToken(), tokens.refreshToken()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        AuthTokens tokens = refreshUseCase.execute(request.refreshToken());
        return ResponseEntity.ok(TokenResponse.bearer(tokens.accessToken(), tokens.refreshToken()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request) {
        logoutUseCase.execute(request.refreshToken(), request.accessToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/introspect")
    public ResponseEntity<IntrospectResponse> introspect(@Valid @RequestBody IntrospectRequest request) {
        IntrospectionResult result = introspectUseCase.execute(request.token());
        IntrospectResponse body = result.active()
                ? IntrospectResponse.active(result.userId(), result.email())
                : IntrospectResponse.inactive();
        return ResponseEntity.ok(body);
    }
}
