package com.example.authservice.application.usecase;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.domain.model.RefreshToken;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Logout must revoke the refresh token AND drop the cached introspection. */
@ExtendWith(MockitoExtension.class)
class LogoutUseCaseCacheTest {

    private static final String ACCESS_TOKEN = "an.access.token";

    @Mock
    RefreshTokenRepository refreshTokenRepository;

    @Mock
    IntrospectCache introspectCache;

    @InjectMocks
    LogoutUseCase useCase;

    @Test
    void revokesTheRefreshTokenAndEvictsTheCachedAccessToken() {
        RefreshToken token = RefreshToken.issue(UUID.randomUUID(), Instant.now());
        when(refreshTokenRepository.findByToken(token.token())).thenReturn(Optional.of(token));

        useCase.execute(token.token(), ACCESS_TOKEN);

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(saved.capture());
        assertThat(saved.getValue().isRevoked()).isTrue();
        verify(introspectCache).evict(ACCESS_TOKEN);
    }

    @Test
    void evictsEvenWhenTheRefreshTokenIsUnknown() {
        when(refreshTokenRepository.findByToken("ghost")).thenReturn(Optional.empty());

        useCase.execute("ghost", ACCESS_TOKEN);

        verify(refreshTokenRepository, never()).save(any());
        verify(introspectCache).evict(ACCESS_TOKEN);
    }

    @Test
    void anAlreadyRevokedTokenIsNotSavedAgainButTheCacheIsStillEvicted() {
        RefreshToken revoked = RefreshToken.issue(UUID.randomUUID(), Instant.now()).revoke(Instant.now());
        when(refreshTokenRepository.findByToken(revoked.token())).thenReturn(Optional.of(revoked));

        useCase.execute(revoked.token(), ACCESS_TOKEN);

        verify(refreshTokenRepository, never()).save(any());
        verify(introspectCache).evict(ACCESS_TOKEN);
    }

    @Test
    void logoutWithoutAnAccessTokenStillRevokes() {
        RefreshToken token = RefreshToken.issue(UUID.randomUUID(), Instant.now());
        when(refreshTokenRepository.findByToken(token.token())).thenReturn(Optional.of(token));

        useCase.execute(token.token());

        verify(refreshTokenRepository).save(any());
        verify(introspectCache).evict(null);
    }
}
