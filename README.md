# auth-service

Microserviço de autenticação em estilo produção, construído com **Java 21** e **Spring Boot 3**, seguindo **Clean Architecture**. Emite tokens de acesso JWT stateless, persiste refresh tokens rotacionáveis, expõe um endpoint de introspecção para outros serviços e protege o login com rate limiting por IP. Também suporta **login social (OAuth2) com Google e GitHub**.

Foi projetado para ficar à frente de serviços internos (ex.: `order-api` e `payment-api`) que validam o acesso chamando `POST /auth/introspect` em vez de compartilhar o segredo de assinatura.

---

## Demo ao vivo

**Base URL:** https://auth-service-81m6.onrender.com

> ⚠️ **Cold start:** hospedado no free tier do Render, que desliga a instância após ~15 min de inatividade. A **primeira** requisição pode levar **30–60 segundos** enquanto o serviço acorda — basta repetir se der timeout.

```bash
# Registra um novo usuário
curl -s -X POST https://auth-service-81m6.onrender.com/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"demo@example.com","password":"s3cret-pass"}'

# Login (retorna um par access + refresh novo)
curl -s -X POST https://auth-service-81m6.onrender.com/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"demo@example.com","password":"s3cret-pass"}'
```

---

## Stack

| Área | Tecnologia |
|---|---|
| Linguagem | Java 21 (records, domínio expressivo) |
| Framework | Spring Boot 3.4 (Web, Security, Data JPA, Validation) |
| Login social | OAuth2 Client (Google, GitHub) |
| Tokens de acesso | [jjwt](https://github.com/jwtk/jjwt) 0.12 (JWT HS384) |
| Hash de senha | BCrypt (força 12) |
| Banco de dados | PostgreSQL 16 |
| Migrations | Flyway |
| Build | Gradle (Kotlin DSL) + wrapper |
| Testes | JUnit 5 + Testcontainers (Postgres real) |
| Infra local | Docker Compose |

---

## Arquitetura

Clean Architecture em quatro camadas. A regra de dependência aponta **para dentro**: `domain` não conhece o framework, `application` depende só de `domain` e das suas próprias **portas** (interfaces), e todo código de framework/IO vive em `infra`.

```
┌─────────────────────────────────────────────────────────────┐
│  api            Controllers · DTOs (records) · error handler │  fronteira HTTP
│                 AuthController, OAuthController, ...          │
├─────────────────────────────────────────────────────────────┤
│  application    Casos de uso + portas (interfaces)           │  orquestração
│                 Register/Login/.../Introspect, OAuthUseCase   │
│                 portas: PasswordHasher, TokenService,        │
│                         OAuthUserInfoClient, IntrospectCache │
├─────────────────────────────────────────────────────────────┤
│  domain         Modelo de negócio puro — sem Spring, sem JPA │  regras centrais
│                 User, RefreshToken, UserStatus, OAuthProvider│
│                 interfaces de repositório, exceções          │
├─────────────────────────────────────────────────────────────┤
│  infra          Adaptadores: implementam portas/repositórios │  framework / IO
│                 entidades JPA, repos Spring Data,            │
│                 JwtTokenProvider, BCryptPasswordHasher,      │
│                 oauth/ (client + resolução de e-mail),       │
│                 cache/ (Redis + NoOp IntrospectCache),       │
│                 LoginRateLimitFilter, SecurityConfig         │
└─────────────────────────────────────────────────────────────┘
       ▲ dependências apenas para dentro — infra → application → domain
```

```
com.example.authservice
├── api
│   ├── controller   → AuthController, OAuthController
│   ├── dto          → *Request / *Response (Java records)
│   └── error        → ApiError, GlobalExceptionHandler
├── application
│   ├── port         → PasswordHasher, TokenService, OAuthUserInfoClient, IntrospectCache
│   └── usecase      → Register/Login/Refresh/Logout/Introspect/OAuth + result records
├── domain
│   ├── model        → User, RefreshToken, UserStatus, OAuthProvider
│   ├── repository   → UserRepository, RefreshTokenRepository (interfaces)
│   └── exception    → AuthException + subtipos
└── infra
    ├── entity       → UserEntity, RefreshTokenEntity (JPA)
    ├── repository   → repos Spring Data + adaptadores das portas de domínio
    ├── security     → JwtTokenProvider, BCryptPasswordHasher, LoginRateLimitFilter
    ├── oauth        → SpringOAuthUserInfoClient, GithubEmailResolver
    ├── cache        → RedisIntrospectCache, NoOpIntrospectCache
    └── config       → SecurityConfig, PropertiesConfig, CacheConfig
```

---

## Endpoints

Base URL: `http://localhost:8080`. Todos os corpos de request/response são JSON.

### `POST /auth/register`
Cria um usuário `ACTIVE` e retorna um par de tokens novo.

**Request**
```json
{ "email": "alice@example.com", "password": "s3cret-pass" }
```
**Response** `201 Created`
```json
{
  "accessToken": "eyJhbGciOiJIUzM4NCJ9...",
  "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52",
  "tokenType": "Bearer"
}
```
Erros: `409 email_already_used`, `400 validation_error`.

### `POST /auth/login`
Autentica credenciais e emite um novo par de tokens. Limitado a **5 tentativas/min por IP**.

**Request**
```json
{ "email": "alice@example.com", "password": "s3cret-pass" }
```
**Response** `200 OK` — mesmo formato do register.

Erros: `401 invalid_credentials`, `403 user_not_active`, `429 too_many_requests`.

### `POST /auth/refresh`
Valida um refresh token armazenado (não revogado, não expirado, dono ainda `ACTIVE`) e emite um novo access token. O refresh token em si é retornado inalterado.

**Request**
```json
{ "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52" }
```
**Response** `200 OK`
```json
{
  "accessToken": "eyJhbGciOiJIUzM4NCJ9...(novo)",
  "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52",
  "tokenType": "Bearer"
}
```
Erros: `401 invalid_refresh_token`, `403 user_not_active`.

### `POST /auth/logout`
Revoga o refresh token do dispositivo atual (seta `revokedAt`). Idempotente — tokens desconhecidos/já revogados retornam o mesmo status.

`accessToken` é **opcional**: quando enviado, a entrada correspondente no cache de introspecção é removida, de forma que a próxima introspecção revalida o token em vez de repetir um `active: true` cacheado.

**Request**
```json
{
  "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52",
  "accessToken": "eyJhbGciOiJIUzM4NCJ9..."
}
```
**Response** `204 No Content`

### `POST /auth/introspect`
Valida **assinatura + expiração** de um access token e confirma que o usuário ainda existe e está `ACTIVE`. Feito para outros serviços verificarem tokens sem deter a chave de assinatura.

O resultado é cacheado no Redis por `INTROSPECT_CACHE_TTL` segundos (padrão 300) sob a chave `introspect:<sha256(token)>` — o token puro nunca vai para o Redis. Ver [Cache de introspecção](#cache-de-introspecção-redis).

**Request**
```json
{ "token": "eyJhbGciOiJIUzM4NCJ9..." }
```
**Response** `200 OK` (válido)
```json
{ "active": true, "userId": "d9ad13f7-5f6b-4750-b0a2-b49047d27020", "email": "alice@example.com" }
```
**Response** `200 OK` (inválido/expirado/bloqueado)
```json
{ "active": false, "userId": null, "email": null }
```

---

## Autenticação Social (OAuth2)

Login com **Google** e **GitHub** via **OAuth2 Authorization Code flow**. O callback resolve a conta (vincula/cria) e devolve **o mesmo `TokenResponse`** de `login`/`register` (JWT de acesso + refresh) — mantendo o contrato consistente para os consumidores.

### Fluxo Authorization Code

```
 Browser              auth-service                 Google / GitHub
   │                       │                             │
   │ GET /auth/google      │                             │
   │──────────────────────▶│  monta a URL de autorização │
   │ ◀── 302 Location ─────│  (client_id, scope,         │
   │                       │   redirect_uri, state)      │
   │                                                     │
   │ ── redirect para o provedor ───────────────────────▶│  usuário consente
   │ ◀── 302 de volta p/ /auth/google/callback?code=… ──│
   │                       │                             │
   │ GET /callback?code=…  │                             │
   │──────────────────────▶│ troca code por access_token │
   │                       │────────────────────────────▶│
   │                       │ ◀──────── access_token ─────│
   │                       │ GET userinfo ──────────────▶│
   │                       │ ◀── { id, email, name } ────│
   │                       │  vincula / cria usuário     │
   │                       │  emite JWT + refresh        │
   │ ◀── 200 { accessToken, refreshToken, "Bearer" } ───│
```

### Endpoints

| Método & rota | Descrição |
|---|---|
| `GET /auth/google` | Redireciona (**302**) para a tela de consentimento do Google. |
| `GET /auth/google/callback?code=…` | Processa o retorno do Google: troca o `code`, resolve a conta e retorna o par de tokens. |
| `GET /auth/github` | Redireciona (**302**) para a tela de consentimento do GitHub. |
| `GET /auth/github/callback?code=…` | Processa o retorno do GitHub (inclui a resolução de **e-mail privado**) e retorna o par de tokens. |

> **Nota:** o callback devolve o `TokenResponse` em JSON para manter o contrato igual ao dos demais endpoints. Em produção você normalmente faria um **302 para o seu SPA** carregando o token (ex.: em um fragmento de URL). Os endpoints ficam sob `/auth/**`, que é público na `SecurityConfig`.

---

## Vinculação de Conta

O **e-mail** é a chave de identidade entre provedores — um mesmo usuário pode ter Google **e** GitHub vinculados à mesma conta. O `OAuthUseCase` decide o que fazer:

| Situação | Comportamento |
|---|---|
| E-mail **existe** e o provedor **ainda não** está vinculado | **Vincula** (seta `google_id`/`github_id`) e autentica |
| E-mail **existe** e o provedor **já** está vinculado | **Autentica** |
| E-mail **não existe** | **Cria** conta nova **sem senha** e autentica |

Detalhes:

- **Conta criada via OAuth não tem senha** (`password` é nullable). Uma conta apenas-OAuth **não** consegue logar por `POST /auth/login` — retorna `401 invalid_credentials`.
- **Mesmo e-mail → vincula automaticamente.** Quem se registrou por e-mail+senha e depois entra com o Google (mesmo e-mail) tem a conta **vinculada**: o `id` e a senha são preservados, e o `google_id` passa a existir. Não é criada uma segunda conta.
- O nome de exibição (`name`) do provedor é preenchido no cadastro/vinculação quando ainda não houver um.

Esquema (migration `V2__add_oauth_fields.sql`):

```sql
ALTER TABLE auth.users ADD COLUMN google_id VARCHAR(255) UNIQUE;
ALTER TABLE auth.users ADD COLUMN github_id VARCHAR(255) UNIQUE;
ALTER TABLE auth.users ADD COLUMN name      VARCHAR(255);
ALTER TABLE auth.users ALTER COLUMN password DROP NOT NULL;
```

---

## Fluxo ponta a ponta

```
 Client                         auth-service                     Postgres
   │                                  │                              │
   │ 1. POST /auth/register           │                              │
   │─────────────────────────────────▶  cria usuário (hash BCrypt)  │
   │                                  │  grava refresh token ───────▶│
   │ ◀── 201 {access, refresh} ───────│                              │
   │                                  │                              │
   │ 2. POST /auth/login              │                              │
   │─────────────────────────────────▶  verifica a senha            │
   │                                  │  emite novo refresh token ──▶│
   │ ◀── 200 {access, refresh} ───────│                              │
   │                                  │                              │
   │ 2b. Login social (OAuth2)        │            Google / GitHub   │
   │  GET /auth/{google,github}       │                 │            │
   │─────────────────────────────────▶ 302 ▶ consentimento          │
   │  GET /auth/.../callback?code=…   │                 │            │
   │─────────────────────────────────▶ troca code, userinfo ───────▶│
   │                                  │ vincula/cria, grava refresh ▶│
   │ ◀── 200 {access, refresh} ───────│                              │
   │                                  │                              │
   │ 3. chama serviço downstream com  │     order-api / payment-api  │
   │    Authorization: Bearer <access>│        │                     │
   │                                  │        │ POST /auth/introspect│
   │                                  │ ◀──────┤ {token}              │
   │                                  │ ───────▶ {active,userId,email}│
   │                                  │                              │
   │ 4. POST /auth/refresh (access expira após 15 min)              │
   │─────────────────────────────────▶  valida refresh token ─────▶│
   │ ◀── 200 {novo access} ───────────│                              │
   │                                  │                              │
   │ 5. POST /auth/logout             │                              │
   │─────────────────────────────────▶  revoga refresh token ─────▶│
   │ ◀── 204 ─────────────────────────│   (o access segue válido até │
   │                                  │    expirar — ver abaixo)     │
```

---

## Decisões técnicas

### Access token stateless (15 min) vs refresh token stateful (30 dias)
O **access token** é um JWT autocontido assinado com HS384. Qualquer serviço o valida sem ida ao banco, o que mantém o caminho quente rápido e permite escalar o auth de forma independente. O preço do token autocontido é não poder ser revogado individualmente — por isso a vida dele é curta (**15 minutos**), limitando o estrago de um token vazado.

O **refresh token** é um UUID aleatório guardado no Postgres com `expiresAt` e `revokedAt`. Por ser stateful, *pode* ser revogado a qualquer momento e vive muito (**30 dias**), mantendo o usuário logado sem redigitar credenciais. Stateless de vida curta + stateful de vida longa é a forma padrão de ter performance e revogabilidade juntas.

### Por que o logout não invalida o access token
O logout revoga apenas o **refresh token**. O access token é stateless por design: não há nada guardado no servidor para desligar, então ele segue válido até expirar (no máximo 15 minutos depois). Tornar o logout instantâneo para access tokens exigiria consultar uma lista de revogação a cada request — o que transformaria o token stateless de volta em stateful e derrotaria seu propósito. O TTL de 15 minutos é o custo deliberado e limitado desse design. (Para revogação dura e imediata, a introspecção já revalida o status do usuário — um usuário `BLOCKED`/`SUSPENDED` falha na introspecção assim que o cache é consultado de novo.) O logout envia o `accessToken` junto justamente para **remover a entrada cacheada**: isso não invalida o JWT, apenas garante que a próxima introspecção revalide de fato em vez de responder a partir do cache.

### Cache de introspecção (Redis)
`/auth/introspect` é o endpoint mais chamado do serviço — todo outro serviço bate nele a cada request autenticado — e cada chamada custava uma verificação de assinatura **mais uma ida ao Postgres**. O cache é **cache-aside** sobre Redis: consulta primeiro, e só em miss valida o token e grava o resultado.

- **Chave `introspect:<sha256(token)>`**, nunca o token puro: um dump da keyspace do Redis não entrega bearer tokens reutilizáveis.
- **TTL padrão de 300s**, sempre abaixo do TTL do access token (15 min) — uma entrada cacheada não pode sobreviver ao token que descreve.
- **Resultados `inactive` também são cacheados**, senão uma enxurrada de tokens inválidos continuaria martelando o banco.
- **Falha aberta**: qualquer erro do Redis é logado e tratado como miss. Um cache indisponível degrada a latência, nunca derruba a autenticação.
- **`redis.enabled=false`** troca a implementação pelo `NoOpIntrospectCache` — o serviço sobe e funciona sem Redis nenhum.
- **A porta `IntrospectCache` fica em `application/port/`** junto das demais; `infra/cache/` só tem os adaptadores. A regra de dependência segue apontando para dentro: o caso de uso não sabe que existe Redis.

O trade-off é a janela de propagação: bloquear um usuário só passa a valer na introspecção depois que a entrada expira (≤ TTL). O logout resolve o caso do próprio usuário chamando `evict` no access token enviado.

### Por que BCrypt força 12
BCrypt é adaptativo: o fator de custo define quantas rodadas de hashing rodam, então pode ser ajustado para continuar caro conforme o hardware evolui. **Força 12** (2¹² rodadas) é um equilíbrio atual e amplamente recomendado — lento o bastante (dezenas de ms por hash) para encarecer brute-force offline, rápido o bastante para não pesar na latência de login nem virar vetor de DoS.

### Por que introspecção em vez de compartilhar o segredo de assinatura
Serviços downstream (`order-api`, `payment-api`) verificam tokens chamando `POST /auth/introspect` em vez de deter a chave de assinatura JWT. Isso significa:
- **O segredo nunca sai do auth-service.** Menos cópias da chave = superfície de ataque menor; rotacionar a chave toca um serviço só.
- **A validação inclui o estado vivo do usuário.** A introspecção revalida que o usuário existe e está `ACTIVE`, então um usuário bloqueado/suspenso é rejeitado na hora — algo que a verificação de assinatura estática sozinha não faz.
- **Controle central.** A política de auth mora em um lugar, sem duplicação (e divergência) em cada consumidor.

O custo é uma chamada de rede por validação; em caminhos sensíveis à latência o serviço pode cachear o resultado por alguns segundos.

### Por que `OAuthUserInfoClient` como porta (Clean Architecture)
O handshake com o provedor externo (trocar o `code` por token e chamar o userinfo) é **IO de framework** — não pertence ao caso de uso. Então o `OAuthUseCase` depende apenas da **porta** `OAuthUserInfoClient` (interface na camada `application`), enquanto a implementação real (`SpringOAuthUserInfoClient`, que usa `RestClient` + `ClientRegistrationRepository`) vive em `infra`. Ganhos:
- **Domínio/aplicação testáveis sem rede:** nos testes de integração a porta é mockada, então validamos callback → JWT → banco de forma hermética e determinística, sem depender de Google/GitHub.
- **Provedor plugável:** trocar o mecanismo de fetch (ou adicionar um provedor) não toca a regra de negócio.
- **Regra de dependência preservada:** `application` não importa nada de `org.springframework.web` nem de OAuth2.

### Como o e-mail privado do GitHub é resolvido
O GitHub omite o e-mail no `GET /user` quando o usuário o mantém privado. Nesse caso o cliente consulta `GET /user/emails` e escolhe o melhor e-mail: **primário + verificado**, senão qualquer **verificado**, senão o primeiro disponível. Essa seleção fica isolada numa função pura (`GithubEmailResolver`), sem HTTP, coberta por testes unitários — o cliente real apenas a alimenta com a lista retornada pela API.

### Rate limiting (em memória) — e sua limitação
`POST /auth/login` é limitado a **5 tentativas por minuto por IP** via um filtro de janela fixa em memória (`LoginRateLimitFilter`). Simples, sem dependências, e correto para uma instância única.

**Limitação:** os contadores vivem no heap da JVM, então cada instância tem sua própria janela. Atrás de um load balancer com N réplicas o limite efetivo vira ~`5 × N`. Para produção, apoie o limitador em **Redis** (contadores compartilhados / janela deslizante) para o limite valer em todo o cluster.

---

## Rodando localmente

Requisitos: JDK 21, Docker.

```bash
# 1. sobe Postgres + Redis
docker compose up -d

# 2. roda o serviço (Flyway aplica as migrations no boot)
./gradlew bootRun
```

A API fica em `http://localhost:8080`. Smoke test rápido:

```bash
curl -s -X POST http://localhost:8080/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"s3cret-pass"}'
```

Configuração (sobrescrevível por variáveis de ambiente):

| Variável | Default | Propósito |
|---|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/authdb` | URL JDBC |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | `auth` / `auth` | Credenciais do banco |
| `PORT` | `8080` | Porta HTTP (o Render injeta automaticamente) |
| `AUTH_JWT_SECRET` | chave de dev no `application.yml` | Chave HMAC 256-bit em Base64 — **defina em produção** |
| `AUTH_JWT_ACCESS_TTL_MINUTES` | `15` | Tempo de vida do access token, em minutos |
| `REDIS_URL` | `redis://localhost:6379` | Redis do cache de introspecção |
| `REDIS_ENABLED` | `true` | `false` desliga o cache (`NoOpIntrospectCache`) e dispensa o Redis |
| `INTROSPECT_CACHE_TTL` | `300` | TTL das entradas de introspecção, em segundos — mantenha abaixo do TTL do access token |
| `GOOGLE_CLIENT_ID` | `mock-google-id` | OAuth2 Client ID do Google — **defina em produção** |
| `GOOGLE_CLIENT_SECRET` | `mock-google-secret` | OAuth2 Client Secret do Google — **defina em produção** |
| `GITHUB_CLIENT_ID` | `mock-github-id` | OAuth2 Client ID do GitHub — **defina em produção** |
| `GITHUB_CLIENT_SECRET` | `mock-github-secret` | OAuth2 Client Secret do GitHub — **defina em produção** |

> Os defaults `mock-*` deixam o serviço subir e os testes rodarem sem credenciais reais. O login social de verdade exige registrar as aplicações OAuth no Google/GitHub e informar as credenciais acima, com a redirect URI apontando para `…/auth/{google,github}/callback`.

---

## Deploy (Docker / Render)

O serviço traz um `Dockerfile` multi-stage (Java 21, non-root, heap ciente do container). O Flyway roda as migrations num schema **`auth`** dedicado no startup.

```bash
docker build -t auth-service .
docker run -p 8080:8080 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://<host>:5432/authdb \
  -e SPRING_DATASOURCE_USERNAME=... -e SPRING_DATASOURCE_PASSWORD=... \
  -e AUTH_JWT_SECRET=<chave-base64-256-bit> \
  auth-service
```

No **Render**: crie um *Web Service* a partir deste repo (runtime Docker) mais um PostgreSQL gerenciado, defina as variáveis acima (o Render injeta `PORT`) e aponte o health check para `/actuator/health`.

---

## Rodando os testes

```bash
./gradlew test
```

Os testes usam **Testcontainers** para subir PostgreSQL e Redis reais (o Docker precisa estar rodando). `AuthFlowIntegrationTest` cobre o ciclo completo ponta a ponta:

1. Register → par de tokens
2. Login → par de tokens
3. Introspect de um access token válido → `active: true`
4. Logout → refresh token revogado
5. Introspect após logout → **ainda `active: true`** (access token é stateless)
6. Refresh com o token revogado → `401`

…mais um teste de rate limit garantindo que o 6º login dentro de um minuto retorna `429`.

**Login social** (`OAuthIntegrationTest`, com a porta `OAuthUserInfoClient` mockada):

- Callback Google → **cria** usuário sem senha, com `google_id`, e retorna JWT válido (verificado via `/introspect`)
- Callback GitHub (e-mail privado já resolvido) → cria usuário com `github_id`
- Conta por senha + login Google no mesmo e-mail → **vincula** (mesmo `id`, senha preservada)
- `GET /auth/google` → **302** para `accounts.google.com`

…mais `GithubEmailResolverTest` cobrindo a escolha do e-mail primário/verificado.

**Cache de introspecção:**

- `IntrospectCacheIntegrationTest` (Postgres + Redis reais) — a segunda introspecção vem do cache (provado bloqueando o usuário no banco entre as duas chamadas: a resposta continua `active`), o TTL configurado é aplicado à chave, a chave nunca contém o token puro, e o logout invalida a entrada (a introspecção seguinte revalida e retorna `active: false`)
- `RedisIntrospectCacheTest` (Redis real) — round-trip put/get, expiração real com TTL curto, `evict`, hash da chave
- `IntrospectUseCaseCacheTest` / `LogoutUseCaseCacheTest` — cache-aside e eviction isolados, sem infraestrutura
- `NoRedisIntrospectIntegrationTest` — com `REDIS_ENABLED=false` e **nenhum Redis no ar**, o app sobe no `NoOpIntrospectCache` e o fluxo completo funciona

---

## Próximos passos

- **Rate limiting com Redis** — trocar a janela em memória por uma janela deslizante compartilhada no Redis, para o limite valer entre instâncias.
- **Callback social → SPA** — redirecionar o callback para o front-end carregando o token (via env), em vez de devolver JSON.
- **Gestão de vínculos** — endpoints para desvincular um provedor e listar as identidades sociais conectadas à conta.
- **Integração com `order-api` e `payment-api`** — conectar esses serviços ao `/auth/introspect` (com cache curto) para validarem acesso sem a chave de assinatura.
