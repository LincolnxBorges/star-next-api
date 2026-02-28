# Multi-Tenant Security Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Implement JWT-based multi-tenant whitelabel security with users, tenants, units, role-based access control, and tenant isolation.

**Architecture:** Spring Security filter chain with JWT (JJWT), multi-tenant isolation via TenantContextHolder (ThreadLocal), two-layer tenant enforcement (filter + repository). Entities: User, Tenant, Unit, UserTenantRole, UserUnitAssignment, RefreshToken.

**Tech Stack:** Spring Boot 4.0.3, Spring Security 7.0.3, JJWT 0.12.6, PostgreSQL 17, Flyway, Lombok, Java 25

**Design Doc:** `docs/plans/2026-02-28-multi-tenant-security-design.md`

---

### Task 1: Add JJWT and spring-dotenv dependencies

**Files:**
- Modify: `build.gradle.kts`

**Step 1: Add dependencies to build.gradle.kts**

Add JJWT and spring-dotenv inside the `dependencies` block:

```kotlin
implementation("io.jsonwebtoken:jjwt-api:0.12.6")
runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
implementation("me.paulschwarz:spring-dotenv:4.0.0")
```

**Step 2: Verify dependencies resolve**

Run: `./gradlew dependencies --configuration compileClasspath 2>&1 | grep -E "jjwt|dotenv"`
Expected: Lines showing jjwt-api and spring-dotenv resolved

**Step 3: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add build.gradle.kts
git commit -m "feat: add JJWT and spring-dotenv dependencies"
```

---

### Task 2: Create Flyway migrations

**Files:**
- Create: `src/main/resources/db/migration/V1__create_users_table.sql`
- Create: `src/main/resources/db/migration/V2__create_tenants_table.sql`
- Create: `src/main/resources/db/migration/V3__create_units_table.sql`
- Create: `src/main/resources/db/migration/V4__create_user_tenant_roles_table.sql`
- Create: `src/main/resources/db/migration/V5__create_user_unit_assignments_table.sql`
- Create: `src/main/resources/db/migration/V6__create_refresh_tokens_table.sql`
- Create: `src/main/resources/db/migration/V7__seed_initial_data.sql`

**Step 1: Create V1__create_users_table.sql**

```sql
CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email           VARCHAR(255) UNIQUE NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    full_name       VARCHAR(255) NOT NULL,
    phone           VARCHAR(20),
    active          BOOLEAN NOT NULL DEFAULT true,
    email_verified  BOOLEAN NOT NULL DEFAULT false,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_users_email ON users(email);
```

**Step 2: Create V2__create_tenants_table.sql**

```sql
CREATE TABLE tenants (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug          VARCHAR(100) UNIQUE NOT NULL,
    name          VARCHAR(255) NOT NULL,
    logo_url      VARCHAR(512),
    primary_color VARCHAR(7),
    owner_id      UUID NOT NULL,
    active        BOOLEAN NOT NULL DEFAULT true,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_tenants_slug  ON tenants(slug);
CREATE INDEX idx_tenants_owner ON tenants(owner_id);

ALTER TABLE tenants
    ADD CONSTRAINT fk_tenants_owner
    FOREIGN KEY (owner_id) REFERENCES users(id);
```

**Step 3: Create V3__create_units_table.sql**

```sql
CREATE TABLE units (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL,
    name        VARCHAR(255) NOT NULL,
    address     VARCHAR(512),
    city        VARCHAR(100),
    state       CHAR(2),
    active      BOOLEAN NOT NULL DEFAULT true,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_units_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE
);

CREATE INDEX idx_units_tenant ON units(tenant_id);
```

**Step 4: Create V4__create_user_tenant_roles_table.sql**

```sql
CREATE TABLE user_tenant_roles (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL,
    tenant_id   UUID NOT NULL,
    role        VARCHAR(20) NOT NULL CHECK (role IN ('OWNER','ADMIN','MANAGER','SELLER')),
    active      BOOLEAN NOT NULL DEFAULT true,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_utr_user   FOREIGN KEY (user_id)   REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_utr_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE,
    CONSTRAINT uq_user_tenant UNIQUE (user_id, tenant_id)
);

CREATE INDEX idx_utr_user   ON user_tenant_roles(user_id);
CREATE INDEX idx_utr_tenant ON user_tenant_roles(tenant_id);
```

**Step 5: Create V5__create_user_unit_assignments_table.sql**

```sql
CREATE TABLE user_unit_assignments (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL,
    unit_id     UUID NOT NULL,
    tenant_id   UUID NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_uua_user   FOREIGN KEY (user_id)   REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_uua_unit   FOREIGN KEY (unit_id)   REFERENCES units(id) ON DELETE CASCADE,
    CONSTRAINT fk_uua_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE,
    CONSTRAINT uq_user_unit  UNIQUE (user_id, unit_id)
);

CREATE INDEX idx_uua_user_tenant ON user_unit_assignments(user_id, tenant_id);
CREATE INDEX idx_uua_unit        ON user_unit_assignments(unit_id);
```

**Step 6: Create V6__create_refresh_tokens_table.sql**

```sql
CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL,
    tenant_id   UUID NOT NULL,
    token_hash  VARCHAR(255) UNIQUE NOT NULL,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked     BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_rt_user   FOREIGN KEY (user_id)   REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_rt_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE
);

CREATE INDEX idx_rt_token_hash ON refresh_tokens(token_hash);
CREATE INDEX idx_rt_user       ON refresh_tokens(user_id);
```

**Step 7: Create V7__seed_initial_data.sql**

Generate bcrypt hash for 'changeme' first:
Run: `./gradlew bootRun` (or use an online bcrypt generator) — the actual hash will be generated at implementation time using `BCryptPasswordEncoder`.

```sql
-- Platform bootstrap user
-- Password: 'Star@2026!' bcrypt-hashed
INSERT INTO users (id, email, password_hash, full_name, active, email_verified)
VALUES (
    'a0000000-0000-0000-0000-000000000001',
    'admin@starprotecao.com.br',
    '$2a$12$GENERATED_AT_IMPLEMENTATION_TIME',
    'Star Protecao Admin',
    true,
    true
);
```

**Step 8: Verify migrations run**

Run: `./gradlew bootRun` (start app, let Flyway run migrations, then stop)
Expected: Flyway output showing `Successfully applied 7 migrations`

**Step 9: Commit**

```bash
git add src/main/resources/db/migration/
git commit -m "feat: add Flyway migrations for multi-tenant schema"
```

---

### Task 3: Create domain layer — Enums and BaseEntity

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/enums/TenantRole.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/BaseEntity.java`

**Step 1: Create TenantRole enum**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.enums;

public enum TenantRole {
    OWNER,
    ADMIN,
    MANAGER,
    SELLER
}
```

**Step 2: Create BaseEntity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@MappedSuperclass
public abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}
```

**Step 3: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/
git commit -m "feat: add TenantRole enum and BaseEntity"
```

---

### Task 4: Create domain entities

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/User.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/Tenant.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/Unit.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/UserTenantRole.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/UserUnitAssignment.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/RefreshToken.java`

**Step 1: Create User entity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import jakarta.persistence.*;
import lombok.*;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "users")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User extends BaseEntity {

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    private String phone;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = false;

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<UserTenantRole> tenantRoles = new ArrayList<>();
}
```

**Step 2: Create Tenant entity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import jakarta.persistence.*;
import lombok.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "tenants")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Tenant extends BaseEntity {

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "primary_color", length = 7)
    private String primaryColor;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false)
    private boolean active = true;

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<Unit> units = new ArrayList<>();

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<UserTenantRole> members = new ArrayList<>();
}
```

**Step 3: Create Unit entity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "units")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Unit extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(nullable = false)
    private String name;

    private String address;
    private String city;

    @Column(length = 2)
    private String state;

    @Column(nullable = false)
    private boolean active = true;
}
```

**Step 4: Create UserTenantRole entity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.domain.enums.TenantRole;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "user_tenant_roles",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "tenant_id"}))
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserTenantRole extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TenantRole role;

    @Column(nullable = false)
    private boolean active = true;
}
```

**Step 5: Create UserUnitAssignment entity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import jakarta.persistence.*;
import lombok.*;
import java.util.UUID;

@Entity
@Table(name = "user_unit_assignments",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "unit_id"}))
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserUnitAssignment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
}
```

**Step 6: Create RefreshToken entity**

```java
package br.com.starprotecaoai.starprotecaoapi.domain.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "refresh_tokens")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefreshToken extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(nullable = false)
    private boolean revoked = false;
}
```

**Step 7: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 8: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/entity/
git commit -m "feat: add domain entities (User, Tenant, Unit, UserTenantRole, UserUnitAssignment, RefreshToken)"
```

---

### Task 5: Create repositories

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/UserRepository.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/TenantRepository.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/UnitRepository.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/UserTenantRoleRepository.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/UserUnitAssignmentRepository.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/RefreshTokenRepository.java`

**Step 1: Create all repositories**

All repositories extend `JpaRepository<Entity, UUID>` with tenant-isolated query methods. See design doc section 6 for query conventions — every query on tenant-owned data includes `tenantId` parameter.

Key methods per repository:
- `UserRepository`: `findByEmail(String email)`, `existsByEmail(String email)`
- `TenantRepository`: `findBySlug(String slug)`, `findByIdAndActive(UUID id, boolean active)`
- `UnitRepository`: `findByIdAndTenantId(UUID id, UUID tenantId)`, `findAllByTenantIdAndActive(UUID tenantId, boolean active, Pageable pageable)`
- `UserTenantRoleRepository`: `findByUserIdAndTenantId(UUID userId, UUID tenantId)`, `findAllByTenantId(UUID tenantId, Pageable pageable)`, `existsByUserIdAndTenantId(UUID userId, UUID tenantId)`
- `UserUnitAssignmentRepository`: `findAllByUserIdAndTenantId(UUID userId, UUID tenantId)`, `findByUserIdAndUnitId(UUID userId, UUID unitId)`
- `RefreshTokenRepository`: `findByTokenHash(String tokenHash)`, `revokeAllByUserId(UUID userId)` (custom @Modifying query)

**Step 2: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/domain/repository/
git commit -m "feat: add JPA repositories with tenant-isolated queries"
```

---

### Task 6: Create config layer — JwtConfig, ApplicationConfig, CorsConfig

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/config/JwtConfig.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/config/ApplicationConfig.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/config/CorsConfig.java`

**Step 1: Create JwtConfig**

`@ConfigurationProperties(prefix = "app.jwt")` with fields: `secret` (String), `accessTokenExpiration` (long), `refreshTokenExpiration` (long).

**Step 2: Create ApplicationConfig**

Beans: `PasswordEncoder` (BCryptPasswordEncoder), `AuthenticationManager` (from AuthenticationConfiguration).

**Step 3: Create CorsConfig**

`WebMvcConfigurer` allowing origins `http://localhost:3000`, `http://localhost:5173` for dev. Methods: GET, POST, PUT, DELETE, PATCH. Headers: Authorization, Content-Type, X-Tenant-ID.

**Step 4: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/config/
git commit -m "feat: add JwtConfig, ApplicationConfig, CorsConfig"
```

---

### Task 7: Create security infrastructure — JWT and tenant context

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/security/TenantContextHolder.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/security/JwtTokenProvider.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/security/CustomUserDetails.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/security/JwtAuthenticationFilter.java`

**Step 1: Create TenantContextHolder**

ThreadLocal holder with `setCurrentTenant(UUID)`, `getCurrentTenant()`, `clear()`. See design doc section 6.

**Step 2: Create JwtTokenProvider**

Methods: `generateAccessToken(userId, email, tenantId, role, unitIds)`, `generateRefreshToken()`, `parseAccessToken(token)`, `isTokenValid(token)`, `extractUserId(claims)`, `extractTenantId(claims)`, `extractRole(claims)`. See design doc section 7 for full implementation.

**Step 3: Create CustomUserDetails**

Implements `UserDetails`. Fields: `userId` (UUID), `email`, `passwordHash`, `tenantId` (UUID), `role` (String), `unitIds` (List<UUID>), `active` (boolean). The `getAuthorities()` returns `ROLE_<role>`.

**Step 4: Create JwtAuthenticationFilter**

Extends `OncePerRequestFilter`. Extracts Bearer token from Authorization header, validates via JwtTokenProvider, builds `CustomUserDetails`, sets `UsernamePasswordAuthenticationToken` in `SecurityContextHolder`, sets `TenantContextHolder`. See design doc section 7 for filter chain order.

**Step 5: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 6: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/security/
git commit -m "feat: add JWT token provider, auth filter, and tenant context holder"
```

---

### Task 8: Create SecurityConfig

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/config/SecurityConfig.java`

**Step 1: Create SecurityConfig**

`@Configuration` + `@EnableWebSecurity` + `@EnableMethodSecurity`. Defines `SecurityFilterChain` bean:
- Disable CSRF (stateless API)
- Set session management to STATELESS
- Public endpoints: `/api/v1/auth/**`, `/swagger-ui/**`, `/v3/api-docs/**`, `/actuator/health`
- All other endpoints: authenticated
- Add `JwtAuthenticationFilter` before `UsernamePasswordAuthenticationFilter`
- Custom `AuthenticationEntryPoint` returning 401 JSON
- Custom `AccessDeniedHandler` returning 403 JSON

**Step 2: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/config/SecurityConfig.java
git commit -m "feat: add SecurityConfig with JWT filter chain"
```

---

### Task 9: Create exception handling

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/exception/GlobalExceptionHandler.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/common/ErrorResponse.java`

**Step 1: Create ErrorResponse record**

```java
package br.com.starprotecaoai.starprotecaoapi.application.dto.common;

import java.time.OffsetDateTime;

public record ErrorResponse(
    int status,
    String error,
    String message,
    OffsetDateTime timestamp
) {
    public static ErrorResponse of(int status, String error, String message) {
        return new ErrorResponse(status, error, message, OffsetDateTime.now());
    }
}
```

**Step 2: Create GlobalExceptionHandler**

`@RestControllerAdvice` handling: `EntityNotFoundException` (404), `IllegalArgumentException` (400), `AccessDeniedException` (403), `DuplicateKeyException` / `DataIntegrityViolationException` (409), `MethodArgumentNotValidException` (400 with field errors), generic `Exception` (500).

**Step 3: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/infrastructure/exception/ src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/common/
git commit -m "feat: add global exception handler and ErrorResponse"
```

---

### Task 10: Create auth DTOs

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/auth/LoginRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/auth/AuthResponse.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/auth/RefreshTokenRequest.java`

**Step 1: Create LoginRequest**

Java record with `@NotBlank email`, `@NotBlank password`, `@NotNull UUID tenantId`.

**Step 2: Create AuthResponse**

Java record with `String accessToken`, `String refreshToken`, `UUID userId`, `UUID tenantId`, `String role`.

**Step 3: Create RefreshTokenRequest**

Java record with `@NotBlank String refreshToken`.

**Step 4: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/auth/
git commit -m "feat: add auth DTOs (LoginRequest, AuthResponse, RefreshTokenRequest)"
```

---

### Task 11: Create AuthService

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/AuthService.java`

**Step 1: Create AuthService**

`@Service` with methods:
- `login(LoginRequest)` → AuthResponse: validate credentials, verify tenant membership, generate access+refresh tokens, store refresh token hash
- `refresh(RefreshTokenRequest)` → AuthResponse: validate refresh token hash, check not revoked/expired, rotate (revoke old, issue new pair)
- `logout(UUID userId)` → void: revoke all refresh tokens for user

Key logic:
- Password validation via `PasswordEncoder.matches()`
- Refresh token stored as SHA-256 hash of the raw token
- Refresh token rotation: on each refresh, old token is revoked and new pair issued

**Step 2: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/AuthService.java
git commit -m "feat: add AuthService with login, refresh, logout"
```

---

### Task 12: Create AuthController

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/AuthController.java`

**Step 1: Create AuthController**

`@RestController` `@RequestMapping("/api/v1/auth")` with:
- `POST /login` → `AuthResponse`
- `POST /refresh` → `AuthResponse`
- `POST /logout` → `204 No Content`

**Step 2: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Verify app starts and login endpoint responds**

Run: `./gradlew bootRun` then `curl -X POST http://localhost:8080/api/v1/auth/login -H "Content-Type: application/json" -d '{"email":"test@test.com","password":"test","tenantId":"00000000-0000-0000-0000-000000000001"}'`
Expected: 401 or 400 (user doesn't exist) — NOT 403 (would mean security config is wrong)

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/AuthController.java
git commit -m "feat: add AuthController with login, refresh, logout endpoints"
```

---

### Task 13: Create tenant, user, unit DTOs

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/tenant/CreateTenantRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/tenant/UpdateTenantRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/tenant/TenantResponse.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/user/CreateUserRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/user/UpdateUserRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/user/UserResponse.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/unit/CreateUnitRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/unit/UpdateUnitRequest.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/unit/UnitResponse.java`

All as Java records with validation annotations (`@NotBlank`, `@Email`, `@Size`, etc).

**Step 1: Create all DTOs**

**Step 2: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/dto/
git commit -m "feat: add tenant, user, unit DTOs"
```

---

### Task 14: Create TenantService + TenantController

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/TenantService.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/TenantController.java`

**Step 1: Create TenantService**

Methods: `create(CreateTenantRequest, UUID ownerId)`, `getById(UUID tenantId)`, `getMyTenants(UUID userId)`, `update(UUID tenantId, UpdateTenantRequest)`, `delete(UUID tenantId)`.

Slug generation: normalize tenant name to URL-safe slug (lowercase, hyphens, no special chars).

**Step 2: Create TenantController**

`@RestController` `@RequestMapping("/api/v1/tenants")` with `@PreAuthorize` annotations per endpoint. See design doc section 5 for role requirements.

**Step 3: Compile and verify**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/TenantService.java src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/TenantController.java
git commit -m "feat: add TenantService and TenantController"
```

---

### Task 15: Create UserService + UserController

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/UserService.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/UserController.java`

**Step 1: Create UserService**

Methods: `create(UUID tenantId, CreateUserRequest)`, `getById(UUID tenantId, UUID userId)`, `listByTenant(UUID tenantId, Pageable)`, `update(UUID tenantId, UUID userId, UpdateUserRequest)`, `remove(UUID tenantId, UUID userId)`, `changeRole(UUID tenantId, UUID userId, TenantRole newRole)`.

Key: user creation hashes password via `PasswordEncoder`, creates `UserTenantRole` association.

**Step 2: Create UserController**

`@RestController` `@RequestMapping("/api/v1/tenants/{tenantId}/users")` with role-based `@PreAuthorize`. Cross-checks path `tenantId` against JWT tenant context.

**Step 3: Compile and verify**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/UserService.java src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/UserController.java
git commit -m "feat: add UserService and UserController with tenant-scoped user management"
```

---

### Task 16: Create UnitService + UnitController

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/UnitService.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/UnitController.java`

**Step 1: Create UnitService**

Methods: `create(UUID tenantId, CreateUnitRequest)`, `getById(UUID tenantId, UUID unitId)`, `listByTenant(UUID tenantId, Pageable)`, `update(UUID tenantId, UUID unitId, UpdateUnitRequest)`, `deactivate(UUID tenantId, UUID unitId)`.

**Step 2: Create UnitController**

`@RestController` `@RequestMapping("/api/v1/tenants/{tenantId}/units")`.

**Step 3: Compile and verify**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/UnitService.java src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/UnitController.java
git commit -m "feat: add UnitService and UnitController"
```

---

### Task 17: Create UserUnitService + UserUnitController

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/UserUnitService.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/UserUnitController.java`

**Step 1: Create UserUnitService**

Methods: `assign(UUID tenantId, UUID userId, UUID unitId)`, `remove(UUID tenantId, UUID userId, UUID unitId)`, `getAssignments(UUID tenantId, UUID userId)`.

Validations: verify user belongs to tenant, verify unit belongs to tenant, prevent duplicate assignments.

**Step 2: Create UserUnitController**

`@RestController` `@RequestMapping("/api/v1/tenants/{tenantId}/users/{userId}/units")`.

**Step 3: Compile and verify**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/application/service/UserUnitService.java src/main/java/br/com/starprotecaoai/starprotecaoapi/api/controller/UserUnitController.java
git commit -m "feat: add UserUnitService and UserUnitController for unit assignments"
```

---

### Task 18: Integration test — full boot and smoke test

**Step 1: Start database**

Run: `docker compose up -d`
Expected: Container running

**Step 2: Start application**

Run: `./gradlew bootRun`
Expected: Application starts successfully with all migrations applied

**Step 3: Smoke test auth flow**

```bash
# 1. Try login (should fail — no tenant exists)
curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"admin@starprotecao.com.br","password":"Star@2026!","tenantId":"00000000-0000-0000-0000-000000000001"}'

# 2. Check Swagger UI loads
curl -s -o /dev/null -w "%{http_code}" http://localhost:8080/swagger-ui/index.html

# 3. Check unauthenticated request is blocked
curl -s -o /dev/null -w "%{http_code}" http://localhost:8080/api/v1/tenants/me
```

Expected: Login returns error (no tenant), Swagger returns 200 or 302, /tenants/me returns 401.

**Step 4: Verify Flyway migrations applied**

```bash
docker exec star-protecao-db psql -U star_protecao -d star_protecao_db -c "\dt"
```

Expected: Tables listed: users, tenants, units, user_tenant_roles, user_unit_assignments, refresh_tokens, flyway_schema_history

**Step 5: Commit any fixes**

If any fixes were needed, commit them.

---

### Task 19: OpenAPI config for Swagger with JWT

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/config/OpenApiConfig.java`

**Step 1: Create OpenApiConfig**

Configure springdoc to add "Bearer JWT" security scheme globally, so Swagger UI shows the "Authorize" button.

**Step 2: Verify Swagger UI shows auth button**

Run app, open `http://localhost:8080/swagger-ui`, verify "Authorize" button appears.

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/config/OpenApiConfig.java
git commit -m "feat: add OpenAPI config with JWT security scheme"
```
