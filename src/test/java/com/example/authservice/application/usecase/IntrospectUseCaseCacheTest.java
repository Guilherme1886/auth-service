package com.example.authservice.application.usecase;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.application.port.TokenService.TokenClaims;
import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.model.UserStatus;
import com.example.authservice.domain.repository.UserRepository;
import com.example.authservice.infra.cache.NoOpIntrospectCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Cache-aside behaviour of the introspection use case, with Redis stubbed out. */
@ExtendWith(MockitoExtension.class)
class IntrospectUseCaseCacheTest {

    private static final String TOKEN = "an.access.token";

    @Mock
    UserRepository userRepository;

    @Mock
    TokenService tokenService;

    @Mock
    IntrospectCache cache;

    User user;

    @BeforeEach
    void setUp() {
        user = activeUser(UUID.randomUUID(), "alice@example.com");
    }

    @Test
    void cacheHitIsReturnedWithoutValidatingTheToken() {
        IntrospectionResult cached = IntrospectionResult.active(user.id(), user.email());
        when(cache.get(TOKEN)).thenReturn(Optional.of(cached));

        IntrospectionResult result = new IntrospectUseCase(userRepository, tokenService, cache).execute(TOKEN);

        assertThat(result).isEqualTo(cached);
        verifyNoInteractions(tokenService, userRepository);
        verify(cache, never()).put(any(), any());
    }

    @Test
    void cacheMissValidatesTheTokenAndStoresTheResult() {
        when(cache.get(TOKEN)).thenReturn(Optional.empty());
        when(tokenService.validateAccessToken(TOKEN))
                .thenReturn(Optional.of(new TokenClaims(user.id(), user.email())));
        when(userRepository.findById(user.id())).thenReturn(Optional.of(user));

        IntrospectionResult result = new IntrospectUseCase(userRepository, tokenService, cache).execute(TOKEN);

        assertThat(result.active()).isTrue();
        assertThat(result.userId()).isEqualTo(user.id());
        verify(cache).put(TOKEN, result);
    }

    @Test
    void secondIntrospectIsServedFromTheCache() {
        IntrospectUseCase useCase = new IntrospectUseCase(userRepository, tokenService, new InMemoryCache());
        when(tokenService.validateAccessToken(TOKEN))
                .thenReturn(Optional.of(new TokenClaims(user.id(), user.email())));
        when(userRepository.findById(user.id())).thenReturn(Optional.of(user));

        IntrospectionResult first = useCase.execute(TOKEN);
        IntrospectionResult second = useCase.execute(TOKEN);

        assertThat(first).isEqualTo(second);
        assertThat(second.active()).isTrue();
        // The expensive path ran exactly once, for the first call.
        verify(tokenService, times(1)).validateAccessToken(TOKEN);
        verify(userRepository, times(1)).findById(user.id());
    }

    @Test
    void inactiveResultsAreCachedToo() {
        when(cache.get(TOKEN)).thenReturn(Optional.empty());
        when(tokenService.validateAccessToken(TOKEN)).thenReturn(Optional.empty());

        IntrospectionResult result = new IntrospectUseCase(userRepository, tokenService, cache).execute(TOKEN);

        assertThat(result.active()).isFalse();
        verify(cache).put(TOKEN, result);
    }

    @Test
    void withTheNoOpCacheEveryCallRevalidates() {
        IntrospectUseCase useCase =
                new IntrospectUseCase(userRepository, tokenService, new NoOpIntrospectCache());
        when(tokenService.validateAccessToken(TOKEN))
                .thenReturn(Optional.of(new TokenClaims(user.id(), user.email())));
        when(userRepository.findById(user.id())).thenReturn(Optional.of(user));

        assertThat(useCase.execute(TOKEN).active()).isTrue();
        assertThat(useCase.execute(TOKEN).active()).isTrue();

        verify(tokenService, times(2)).validateAccessToken(TOKEN);
    }

    private static User activeUser(UUID id, String email) {
        return new User(id, email, "hash", null, null, null, UserStatus.ACTIVE, Instant.now());
    }

    /** Minimal in-memory IntrospectCache so a real hit/miss cycle can be observed. */
    private static final class InMemoryCache implements IntrospectCache {
        private final Map<String, IntrospectionResult> entries = new HashMap<>();

        @Override
        public Optional<IntrospectionResult> get(String token) {
            return Optional.ofNullable(entries.get(token));
        }

        @Override
        public void put(String token, IntrospectionResult result) {
            entries.put(token, result);
        }

        @Override
        public void evict(String token) {
            entries.remove(token);
        }
    }
}
