I now have a complete picture of the project. The codebase is essentially a greenfield project with the scaffolding in place. Let me design the complete architecture.

---

# Star Protecao API — Multi-Tenant Whitelabel Architecture Blueprint

## Patterns & Conventions Found

- **Build**: Gradle Kotlin DSL, Spring Boot 4.0.3, Java 25
- **DB**: PostgreSQL 17, Flyway migrations enabled, `ddl-auto=validate` in all profiles — Hibernate never touches the schema
- **Test**: Testcontainers with `@ServiceConnection` pattern (`postgres:latest` image)
- **Profiles**: `dev` (localhost:5433), `prod` (env vars)
- **Missing from build.gradle.kts**: JJWT dependency — must be added
- **Package root**: `br.com.starprotecaoai.starprotecaoapi`
- **Swagger**: `/swagger-ui` path configured for dev profile

---

## 1. Entity/Table Model — Complete Relational Design

### Core Entities

```
tenants (1) ──────────────── (M) units
    │                              │
    └── (M) user_tenant_roles ─── (M) user_unit_assignments
              │
              └── (1) users
```

### Full Schema Definition

**Table: `tenants`**
```sql
id          UUID PRIMARY KEY DEFAULT gen_random_uuid()
slug        VARCHAR(100) UNIQUE NOT NULL   -- URL-safe identifier e.g. "minha-empresa"
name        VARCHAR(255) NOT NULL
logo_url    VARCHAR(512)
primary_color VARCHAR(7)                  -- hex color #RRGGBB
owner_id    UUID NOT NULL REFERENCES users(id)
active      BOOLEAN NOT NULL DEFAULT true
created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
```

**Table: `users`**
```sql
id              UUID PRIMARY KEY DEFAULT gen_random_uuid()
email           VARCHAR(255) UNIQUE NOT NULL
password_hash   VARCHAR(255) NOT NULL
full_name       VARCHAR(255) NOT NULL
phone           VARCHAR(20)
active          BOOLEAN NOT NULL DEFAULT true
email_verified  BOOLEAN NOT NULL DEFAULT false
created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
```

**Table: `units`** (estabelecimentos/filiais)
```sql
id          UUID PRIMARY KEY DEFAULT gen_random_uuid()
tenant_id   UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE
name        VARCHAR(255) NOT NULL
address     VARCHAR(512)
city        VARCHAR(100)
state       CHAR(2)
active      BOOLEAN NOT NULL DEFAULT true
created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
```

**Table: `user_tenant_roles`** (join table — membership with role)
```sql
id          UUID PRIMARY KEY DEFAULT gen_random_uuid()
user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE
tenant_id   UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE
role        VARCHAR(20) NOT NULL  -- OWNER, ADMIN, MANAGER, SELLER
active      BOOLEAN NOT NULL DEFAULT true
created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
UNIQUE (user_id, tenant_id)
```

**Table: `user_unit_assignments`** (which units a user works in)
```sql
id          UUID PRIMARY KEY DEFAULT gen_random_uuid()
user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE
unit_id     UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE
tenant_id   UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE
created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
UNIQUE (user_id, unit_id)
-- NOTE: tenant_id is denormalized here for fast isolation queries
```

**Table: `refresh_tokens`**
```sql
id              UUID PRIMARY KEY DEFAULT gen_random_uuid()
user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE
tenant_id       UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE
token_hash      VARCHAR(255) UNIQUE NOT NULL
expires_at      TIMESTAMP WITH TIME ZONE NOT NULL
revoked         BOOLEAN NOT NULL DEFAULT false
created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
```

---

## 2. Package Structure — Complete Layout

```
src/main/java/br/com/starprotecaoai/starprotecaoapi/
│
├── StarProtecaoApiApplication.java
│
├── config/
│   ├── SecurityConfig.java              -- Spring Security filter chain
│   ├── JwtConfig.java                   -- JWT secret, expiry, @ConfigurationProperties
│   ├── CorsConfig.java                  -- CORS for SPA
│   ├── OpenApiConfig.java               -- Swagger/OpenAPI configuration
│   └── ApplicationConfig.java           -- PasswordEncoder, AuthenticationManager beans
│
├── domain/
│   ├── entity/
│   │   ├── BaseEntity.java              -- @MappedSuperclass with id, created_at, updated_at
│   │   ├── Tenant.java
│   │   ├── User.java
│   │   ├── Unit.java
│   │   ├── UserTenantRole.java          -- join entity with role enum
│   │   ├── UserUnitAssignment.java      -- join entity
│   │   └── RefreshToken.java
│   │
│   ├── enums/
│   │   └── TenantRole.java              -- OWNER, ADMIN, MANAGER, SELLER
│   │
│   └── repository/
│       ├── TenantRepository.java
│       ├── UserRepository.java
│       ├── UnitRepository.java
│       ├── UserTenantRoleRepository.java
│       ├── UserUnitAssignmentRepository.java
│       └── RefreshTokenRepository.java
│
├── application/
│   ├── service/
│   │   ├── AuthService.java             -- login, register, refresh, logout
│   │   ├── TenantService.java           -- CRUD for tenants
│   │   ├── UserService.java             -- user management within tenant
│   │   ├── UnitService.java             -- CRUD for units
│   │   └── UserUnitService.java         -- assign/remove user from unit
│   │
│   └── dto/
│       ├── auth/
│       │   ├── LoginRequest.java
│       │   ├── RegisterRequest.java
│       │   ├── AuthResponse.java        -- access_token + refresh_token
│       │   └── RefreshTokenRequest.java
│       │
│       ├── tenant/
│       │   ├── CreateTenantRequest.java
│       │   ├── UpdateTenantRequest.java
│       │   └── TenantResponse.java
│       │
│       ├── user/
│       │   ├── CreateUserRequest.java
│       │   ├── UpdateUserRequest.java
│       │   ├── UserResponse.java
│       │   └── InviteUserRequest.java
│       │
│       ├── unit/
│       │   ├── CreateUnitRequest.java
│       │   ├── UpdateUnitRequest.java
│       │   └── UnitResponse.java
│       │
│       └── common/
│           ├── PageResponse.java        -- generic paginated wrapper
│           └── ErrorResponse.java
│
├── infrastructure/
│   ├── security/
│   │   ├── JwtTokenProvider.java        -- generate/validate/parse JWT
│   │   ├── JwtAuthenticationFilter.java -- OncePerRequestFilter
│   │   ├── TenantContextHolder.java     -- ThreadLocal tenant context
│   │   ├── TenantResolutionFilter.java  -- resolves tenant from header/JWT
│   │   ├── CustomUserDetails.java       -- UserDetails impl with tenant context
│   │   └── CustomUserDetailsService.java
│   │
│   └── exception/
│       ├── GlobalExceptionHandler.java  -- @RestControllerAdvice
│       ├── TenantNotFoundException.java
│       ├── UserNotFoundException.java
│       ├── AccessDeniedException.java
│       ├── DuplicateResourceException.java
│       └── InvalidTokenException.java
│
└── api/
    └── controller/
        ├── AuthController.java          -- /api/v1/auth/**
        ├── TenantController.java        -- /api/v1/tenants/**
        ├── UserController.java          -- /api/v1/tenants/{tenantId}/users/**
        ├── UnitController.java          -- /api/v1/tenants/{tenantId}/units/**
        └── UserUnitController.java      -- /api/v1/tenants/{tenantId}/users/{userId}/units/**

src/main/resources/
├── application.properties
├── application-dev.properties
├── application-prod.properties
└── db/migration/
    ├── V1__create_users_table.sql
    ├── V2__create_tenants_table.sql
    ├── V3__create_units_table.sql
    ├── V4__create_user_tenant_roles_table.sql
    ├── V5__create_user_unit_assignments_table.sql
    ├── V6__create_refresh_tokens_table.sql
    └── V7__seed_initial_data.sql
```

---

## 3. Security Architecture

### JWT Token Structure

**Access Token** (15 min, stateless):
```json
{
  "sub": "user-uuid",
  "email": "user@example.com",
  "tenant_id": "tenant-uuid",
  "role": "ADMIN",
  "unit_ids": ["unit-uuid-1", "unit-uuid-2"],
  "iat": 1234567890,
  "exp": 1234568790
}
```

**Refresh Token** (7 days, stored hashed in DB):
- Opaque random token (UUID-based), stored as SHA-256 hash
- Bound to `user_id` + `tenant_id`
- Single-use rotation: each refresh invalidates old token and issues a new one

### Filter Chain Order

```
Request
  │
  ├── CorsFilter                         (order: -2)
  ├── JwtAuthenticationFilter            (order: -1)
  │     - Extracts Bearer token from Authorization header
  │     - Validates signature + expiry
  │     - Parses claims → builds Authentication object
  │     - Sets SecurityContextHolder
  │
  ├── TenantResolutionFilter             (order: 0)
  │     Resolution priority:
  │     1. JWT claim "tenant_id" (primary — used for authenticated requests)
  │     2. X-Tenant-ID header (used for login endpoint where no token exists yet)
  │     3. Path variable extraction (fallback for tenant-scoped endpoints)
  │     Sets TenantContextHolder (ThreadLocal)
  │
  └── Spring Security AuthorizationFilter
        - Checks roles from SecurityContext
        - Method-level @PreAuthorize for fine-grained control
```

### SecurityConfig Filter Chain

```java
// Public endpoints (no authentication required)
POST /api/v1/auth/login
POST /api/v1/auth/register
POST /api/v1/auth/refresh

// Authenticated endpoints — tenant context required
GET  /api/v1/tenants/me                  -- any authenticated user
GET  /api/v1/tenants/{tenantId}/**       -- must be member of that tenant

// Role-gated (enforced via @PreAuthorize at method level)
POST /api/v1/tenants                     -- authenticated (creates tenant, user becomes OWNER)
POST /api/v1/tenants/{tenantId}/users    -- OWNER or ADMIN
DELETE /api/v1/tenants/{tenantId}/users  -- OWNER or ADMIN
POST /api/v1/tenants/{tenantId}/units    -- OWNER or ADMIN
```

### Tenant Isolation Enforcement — Two-Layer Strategy

**Layer 1: Filter-level (TenantResolutionFilter)**
- Every authenticated request must resolve a valid tenant context
- `TenantContextHolder.setCurrentTenant(tenantId)` is called
- Filter verifies the authenticated user is actually a member of that tenant
- If not a member → 403 Forbidden, request never reaches service layer

**Layer 2: Service-level (repository queries)**
- All repository queries include `tenant_id` as a parameter
- Example: `unitRepository.findByIdAndTenantId(unitId, tenantContextHolder.getCurrentTenant())`
- This prevents data leakage even if filter layer is bypassed during testing

### Role Hierarchy (Spring Security)

```java
// TenantRole enum maps to Spring Security GrantedAuthority
OWNER  → ROLE_OWNER  (implies ADMIN, MANAGER, SELLER)
ADMIN  → ROLE_ADMIN  (implies MANAGER, SELLER)
MANAGER → ROLE_MANAGER (implies SELLER)
SELLER  → ROLE_SELLER
```

```java
// @PreAuthorize expressions used in controllers
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")  -- user management
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")  -- unit management
@PreAuthorize("hasRole('OWNER')")              -- tenant deletion
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')") -- read-only
```

---

## 4. Flyway Migration Plan

### Migration Files — Creation Order & Content

**`V1__create_users_table.sql`**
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

**`V2__create_tenants_table.sql`**
```sql
-- tenants references users(owner_id) but users must exist first
-- owner_id FK is added AFTER user_tenant_roles to avoid circular dep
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

CREATE INDEX idx_tenants_slug   ON tenants(slug);
CREATE INDEX idx_tenants_owner  ON tenants(owner_id);

-- FK deferred to V4 to handle circular reference with users
ALTER TABLE tenants
    ADD CONSTRAINT fk_tenants_owner
    FOREIGN KEY (owner_id) REFERENCES users(id);
```

**`V3__create_units_table.sql`**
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

**`V4__create_user_tenant_roles_table.sql`**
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

**`V5__create_user_unit_assignments_table.sql`**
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

**`V6__create_refresh_tokens_table.sql`**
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

**`V7__seed_initial_data.sql`**
```sql
-- Platform super-admin user (no tenant affiliation — for platform management only)
-- Password: 'changeme' bcrypt-hashed
INSERT INTO users (id, email, password_hash, full_name, active, email_verified)
VALUES (
    'a0000000-0000-0000-0000-000000000001',
    'admin@starprotecao.com.br',
    '$2a$12$...bcrypt_hash_of_changeme...',
    'Star Protecao Admin',
    true,
    true
);
```

---

## 5. API Endpoint Design

### Auth Endpoints (no tenant required)

| Method | Path | Body | Response | Description |
|--------|------|------|----------|-------------|
| POST | `/api/v1/auth/register` | `RegisterRequest` | `AuthResponse` | Register + creates tenant |
| POST | `/api/v1/auth/login` | `LoginRequest` + header `X-Tenant-ID` | `AuthResponse` | Login scoped to tenant |
| POST | `/api/v1/auth/refresh` | `RefreshTokenRequest` | `AuthResponse` | Rotate refresh token |
| POST | `/api/v1/auth/logout` | (auth header) | 204 | Revoke refresh token |

### Tenant Endpoints

| Method | Path | Role | Description |
|--------|------|------|-------------|
| POST | `/api/v1/tenants` | Authenticated | Create tenant (caller becomes OWNER) |
| GET | `/api/v1/tenants/me` | Authenticated | List all tenants the caller belongs to |
| GET | `/api/v1/tenants/{tenantId}` | Member | Get tenant details |
| PUT | `/api/v1/tenants/{tenantId}` | OWNER | Update tenant branding/config |
| DELETE | `/api/v1/tenants/{tenantId}` | OWNER | Soft-delete tenant |

### User Endpoints (tenant-scoped)

| Method | Path | Role | Description |
|--------|------|------|-------------|
| GET | `/api/v1/tenants/{tenantId}/users` | OWNER, ADMIN | List all users in tenant |
| POST | `/api/v1/tenants/{tenantId}/users` | OWNER, ADMIN | Create user + assign to tenant |
| GET | `/api/v1/tenants/{tenantId}/users/{userId}` | OWNER, ADMIN, MANAGER | Get user details |
| PUT | `/api/v1/tenants/{tenantId}/users/{userId}` | OWNER, ADMIN | Update user |
| DELETE | `/api/v1/tenants/{tenantId}/users/{userId}` | OWNER, ADMIN | Remove user from tenant |
| PATCH | `/api/v1/tenants/{tenantId}/users/{userId}/role` | OWNER, ADMIN | Change user role |

### Unit Endpoints (tenant-scoped)

| Method | Path | Role | Description |
|--------|------|------|-------------|
| GET | `/api/v1/tenants/{tenantId}/units` | Any member | List all units |
| POST | `/api/v1/tenants/{tenantId}/units` | OWNER, ADMIN | Create unit |
| GET | `/api/v1/tenants/{tenantId}/units/{unitId}` | Any member | Get unit |
| PUT | `/api/v1/tenants/{tenantId}/units/{unitId}` | OWNER, ADMIN | Update unit |
| DELETE | `/api/v1/tenants/{tenantId}/units/{unitId}` | OWNER, ADMIN | Deactivate unit |

### User-Unit Assignment Endpoints

| Method | Path | Role | Description |
|--------|------|------|-------------|
| GET | `/api/v1/tenants/{tenantId}/users/{userId}/units` | OWNER, ADMIN, MANAGER | Get user's unit assignments |
| POST | `/api/v1/tenants/{tenantId}/users/{userId}/units` | OWNER, ADMIN | Assign user to unit |
| DELETE | `/api/v1/tenants/{tenantId}/users/{userId}/units/{unitId}` | OWNER, ADMIN | Remove user from unit |

---

## 6. Multi-Tenant Isolation Strategy

### Resolution Decision

The tenant context is resolved via **JWT claim + X-Tenant-ID header fallback**. Path variable `{tenantId}` is used for routing only — the authoritative tenant context comes from the JWT claim `tenant_id`. This means:

1. On **login** (`POST /auth/login`): client sends `X-Tenant-ID` header → server validates user membership → issues JWT with `tenant_id` embedded in the token
2. On **subsequent requests**: JWT claim `tenant_id` is authoritative → `TenantResolutionFilter` extracts it and loads it into `TenantContextHolder`
3. When the path contains `{tenantId}`, the service layer **cross-checks** that the path `tenantId` matches the JWT `tenant_id` claim → prevents tenant hopping attacks

### TenantContextHolder

```java
// infrastructure/security/TenantContextHolder.java
public class TenantContextHolder {
    private static final ThreadLocal<UUID> CONTEXT = new ThreadLocal<>();

    public static void setCurrentTenant(UUID tenantId) { CONTEXT.set(tenantId); }
    public static UUID getCurrentTenant() { return CONTEXT.get(); }
    public static void clear() { CONTEXT.remove(); }
}
```

The filter calls `TenantContextHolder.clear()` in a `finally` block to prevent thread pool contamination.

### Data Isolation at the Repository Layer

Every repository method that operates on tenant-owned data receives `tenantId` as a parameter. The naming convention enforced across all repositories:

```java
// Good — tenant-isolated
Optional<Unit> findByIdAndTenantId(UUID id, UUID tenantId);
Page<Unit> findAllByTenantId(UUID tenantId, Pageable pageable);
Page<User> findAllByTenantId(UUID tenantId, Pageable pageable); // via join

// Bad — never used (leaks cross-tenant data)
Optional<Unit> findById(UUID id); // Only used in internal admin context
```

---

## 7. Critical Implementation Files — Complete Specification

### File: `build.gradle.kts` — Add JJWT dependency

```kotlin
// Add inside dependencies block
implementation("io.jsonwebtoken:jjwt-api:0.12.6")
runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
```

### File: `application-dev.properties` — JWT config additions

```properties
# JWT
app.jwt.secret=your-256-bit-secret-key-here-replace-in-prod-min-32-chars
app.jwt.access-token-expiration=900000
app.jwt.refresh-token-expiration=604800000
```

### File: `config/JwtConfig.java`

```java
package br.com.starprotecaoai.starprotecaoapi.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Getter @Setter
@Configuration
@ConfigurationProperties(prefix = "app.jwt")
public class JwtConfig {
    private String secret;
    private long accessTokenExpiration;  // milliseconds
    private long refreshTokenExpiration; // milliseconds
}
```

### File: `domain/entity/BaseEntity.java`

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

### File: `domain/entity/User.java`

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

### File: `domain/entity/Tenant.java`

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

### File: `domain/entity/Unit.java`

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

### File: `domain/entity/UserTenantRole.java`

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

### File: `domain/entity/UserUnitAssignment.java`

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
    private UUID tenantId; // denormalized for query performance
}
```

### File: `domain/entity/RefreshToken.java`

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

### File: `domain/enums/TenantRole.java`

```java
package br.com.starprotecaoai.starprotecaoapi.domain.enums;

public enum TenantRole {
    OWNER,
    ADMIN,
    MANAGER,
    SELLER
}
```

### File: `infrastructure/security/JwtTokenProvider.java`

```java
package br.com.starprotecaoai.starprotecaoapi.infrastructure.security;

import br.com.starprotecaoai.starprotecaoapi.config.JwtConfig;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final JwtConfig jwtConfig;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(
            jwtConfig.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String generateAccessToken(UUID userId, String email, UUID tenantId,
                                       String role, List<UUID> unitIds) {
        return Jwts.builder()
            .subject(userId.toString())
            .claim("email", email)
            .claim("tenant_id", tenantId.toString())
            .claim("role", role)
            .claim("unit_ids", unitIds.stream().map(UUID::toString).toList())
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + jwtConfig.getAccessTokenExpiration()))
            .signWith(getSigningKey())
            .compact();
    }

    public String generateRefreshToken() {
        return UUID.randomUUID().toString() + UUID.randomUUID().toString();
    }

    public Claims parseAccessToken(String token) {
        return Jwts.parser()
            .verifyWith(getSigningKey())
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }

    public boolean isTokenValid(String token) {
        try {
            parseAccessToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public UUID extractUserId(Claims claims) {
        return UUID.fromString(claims.getSubject());
    }

    public UUID extractTenantId(Claims claims) {
        return UUID.fromString(claims.get("tenant_id", String.class));
    }

    public String extractRole(Claims claims) {
        return claims.get("role", String.class);
    }
}
```

### File: `infrastructure/security/JwtAuthenticationFilter.java`

```java
package br.com.starprotecaoai.starprotecaoapi.infrastructure.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String token = extractBearerToken(request);

        if (StringUtils.hasText(token) && tokenProvider.isTokenValid(token)) {
            Claims claims = tokenProvider.parseAccessToken(token);
            String role = tokenProvider.extractRole(claims);

            var auth = new UsernamePasswordAuthenticationToken(
                claims,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))
            );
            auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }

        filterChain.doFilter(request, response);
    }

    private String extractBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }
}
```

### File: `infrastructure/security/TenantResolutionFilter.java`

```java
package br.com.starprotecaoai.starprotecaoapi.infrastructure.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TenantResolutionFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {
        try {
            UUID tenantId = resolveTenantId(request);
            if (tenantId != null) {
                TenantContextHolder.setCurrentTenant(tenantId);
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContextHolder.clear(); // Critical: prevent thread pool leakage
        }
    }

    private UUID resolveTenantId(HttpServletRequest request) {
        // Priority 1: JWT claim (authenticated requests)
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Claims claims) {
            String tenantIdStr = claims.get("tenant_id", String.class);
            if (StringUtils.hasText(tenantIdStr)) {
                try { return UUID.fromString(tenantIdStr); }
                catch (IllegalArgumentException ignored) {}
            }
        }

        // Priority 2: X-Tenant-ID header (login endpoint)
        String header = request.getHeader("X-Tenant-ID");
        if (StringUtils.hasText(header)) {
            try { return UUID.fromString(header); }
            catch (IllegalArgumentException ignored) {}
        }

        return null;
    }
}
```

### File: `infrastructure/security/TenantContextHolder.java`

```java
package br.com.starprotecaoai.starprotecaoapi.infrastructure.security;

import java.util.UUID;

public final class TenantContextHolder {

    private static final ThreadLocal<UUID> CONTEXT = new ThreadLocal<>();

    private TenantContextHolder() {}

    public static void setCurrentTenant(UUID tenantId) {
        CONTEXT.set(tenantId);
    }

    public static UUID getCurrentTenant() {
        UUID tenantId = CONTEXT.get();
        if (tenantId == null) {
            throw new IllegalStateException(
                "No tenant context set for the current request thread");
        }
        return tenantId;
    }

    public static UUID getCurrentTenantOrNull() {
        return CONTEXT.get();
    }

    public static void clear() {
        CONTEXT.remove();
    }
}
```

### File: `config/SecurityConfig.java`

```java
package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final TenantResolutionFilter tenantResolutionFilter;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/api/v1/auth/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html",
                    "/v3/api-docs/**",
                    "/actuator/health"
                ).permitAll()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(tenantResolutionFilter, JwtAuthenticationFilter.class)
            .build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
```

### File: `config/CorsConfig.java`

```java
package br.com.starprotecaoai.starprotecaoapi.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import java.util.List;

@Configuration
public class CorsConfig {

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOriginPatterns(List.of("*")); // Restrict in prod via property
        config.setAllowedHeaders(List.of(
            "Authorization", "Content-Type", "X-Tenant-ID"));
        config.setAllowedMethods(List.of(
            "GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }
}
```

### File: `config/OpenApiConfig.java`

```java
package br.com.starprotecaoai.starprotecaoapi.config;

import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.*;
import io.swagger.v3.oas.models.security.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
            .info(new Info()
                .title("Star Protecao API")
                .description("Multi-tenant whitelabel platform API")
                .version("1.0.0")
                .contact(new Contact().name("Star Protecao").email("api@starprotecao.com.br")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
            .components(new Components()
                .addSecuritySchemes("bearerAuth", new SecurityScheme()
                    .name("bearerAuth")
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT")));
    }
}
```

### File: `application/service/AuthService.java`

```java
package br.com.starprotecaoai.starprotecaoapi.application.service;

import br.com.starprotecaoai.starprotecaoapi.application.dto.auth.*;
import br.com.starprotecaoai.starprotecaoapi.domain.entity.*;
import br.com.starprotecaoai.starprotecaoapi.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.domain.repository.*;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.exception.*;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final UserUnitAssignmentRepository userUnitAssignmentRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtTokenProvider tokenProvider;
    private final PasswordEncoder passwordEncoder;
    private final JwtConfig jwtConfig;

    @Transactional
    public AuthResponse login(LoginRequest request, UUID tenantId) {
        User user = userRepository.findByEmail(request.email())
            .orElseThrow(() -> new InvalidCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid credentials");
        }

        UserTenantRole membership = userTenantRoleRepository
            .findByUserIdAndTenantIdAndActiveTrue(user.getId(), tenantId)
            .orElseThrow(() -> new AccessDeniedException("User is not a member of this tenant"));

        List<UUID> unitIds = userUnitAssignmentRepository
            .findUnitIdsByUserIdAndTenantId(user.getId(), tenantId);

        String accessToken = tokenProvider.generateAccessToken(
            user.getId(), user.getEmail(), tenantId,
            membership.getRole().name(), unitIds);

        String rawRefreshToken = tokenProvider.generateRefreshToken();
        String tokenHash = hashToken(rawRefreshToken);

        refreshTokenRepository.revokeAllByUserIdAndTenantId(user.getId(), tenantId);
        refreshTokenRepository.save(RefreshToken.builder()
            .userId(user.getId())
            .tenantId(tenantId)
            .tokenHash(tokenHash)
            .expiresAt(OffsetDateTime.now().plusSeconds(
                jwtConfig.getRefreshTokenExpiration() / 1000))
            .build());

        return new AuthResponse(accessToken, rawRefreshToken);
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        String tokenHash = hashToken(request.refreshToken());
        RefreshToken stored = refreshTokenRepository.findByTokenHashAndRevokedFalse(tokenHash)
            .orElseThrow(() -> new InvalidTokenException("Invalid or expired refresh token"));

        if (stored.getExpiresAt().isBefore(OffsetDateTime.now())) {
            stored.setRevoked(true);
            refreshTokenRepository.save(stored);
            throw new InvalidTokenException("Refresh token has expired");
        }

        // Rotate: revoke old, issue new
        stored.setRevoked(true);
        refreshTokenRepository.save(stored);

        User user = userRepository.findById(stored.getUserId())
            .orElseThrow(() -> new UserNotFoundException("User not found"));

        UserTenantRole membership = userTenantRoleRepository
            .findByUserIdAndTenantIdAndActiveTrue(user.getId(), stored.getTenantId())
            .orElseThrow(() -> new AccessDeniedException("Membership revoked"));

        List<UUID> unitIds = userUnitAssignmentRepository
            .findUnitIdsByUserIdAndTenantId(user.getId(), stored.getTenantId());

        String accessToken = tokenProvider.generateAccessToken(
            user.getId(), user.getEmail(), stored.getTenantId(),
            membership.getRole().name(), unitIds);

        String newRaw = tokenProvider.generateRefreshToken();
        refreshTokenRepository.save(RefreshToken.builder()
            .userId(user.getId())
            .tenantId(stored.getTenantId())
            .tokenHash(hashToken(newRaw))
            .expiresAt(OffsetDateTime.now().plusSeconds(
                jwtConfig.getRefreshTokenExpiration() / 1000))
            .build());

        return new AuthResponse(accessToken, newRaw);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        String tokenHash = hashToken(rawRefreshToken);
        refreshTokenRepository.findByTokenHashAndRevokedFalse(tokenHash)
            .ifPresent(token -> {
                token.setRevoked(true);
                refreshTokenRepository.save(token);
            });
    }

    private String hashToken(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}
```

### File: `infrastructure/exception/GlobalExceptionHandler.java`

```java
package br.com.starprotecaoai.starprotecaoapi.infrastructure.exception;

import br.com.starprotecaoai.starprotecaoapi.application.dto.common.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest req) {
        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors()
            .stream()
            .collect(Collectors.toMap(
                FieldError::getField,
                fe -> fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "invalid",
                (a, b) -> a));

        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Validation failed",
                req.getRequestURI(),
                OffsetDateTime.now(),
                fieldErrors));
    }

    @ExceptionHandler(TenantNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleTenantNotFound(
            TenantNotFoundException ex, HttpServletRequest req) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage(), req);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleUserNotFound(
            UserNotFoundException ex, HttpServletRequest req) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage(), req);
    }

    @ExceptionHandler({AccessDeniedException.class,
                       br.com.starprotecaoai.starprotecaoapi.infrastructure.exception.AccessDeniedException.class})
    public ResponseEntity<ErrorResponse> handleAccessDenied(
            Exception ex, HttpServletRequest req) {
        return error(HttpStatus.FORBIDDEN, "Access denied", req);
    }

    @ExceptionHandler(InvalidTokenException.class)
    public ResponseEntity<ErrorResponse> handleInvalidToken(
            InvalidTokenException ex, HttpServletRequest req) {
        return error(HttpStatus.UNAUTHORIZED, ex.getMessage(), req);
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ErrorResponse> handleDuplicate(
            DuplicateResourceException ex, HttpServletRequest req) {
        return error(HttpStatus.CONFLICT, ex.getMessage(), req);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(
            Exception ex, HttpServletRequest req) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error", req);
    }

    private ResponseEntity<ErrorResponse> error(
            HttpStatus status, String message, HttpServletRequest req) {
        return ResponseEntity.status(status)
            .body(new ErrorResponse(
                status.value(), message, req.getRequestURI(),
                OffsetDateTime.now(), null));
    }
}
```

### File: `application/dto/common/ErrorResponse.java`

```java
package br.com.starprotecaoai.starprotecaoapi.application.dto.common;

import java.time.OffsetDateTime;
import java.util.Map;

public record ErrorResponse(
    int status,
    String message,
    String path,
    OffsetDateTime timestamp,
    Map<String, String> fieldErrors
) {}
```

### File: `application/dto/auth/AuthResponse.java`

```java
package br.com.starprotecaoai.starprotecaoapi.application.dto.auth;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AuthResponse(
    @JsonProperty("access_token")  String accessToken,
    @JsonProperty("refresh_token") String refreshToken
) {}
```

### File: `api/controller/AuthController.java`

```java
package br.com.starprotecaoai.starprotecaoapi.api.controller;

import br.com.starprotecaoai.starprotecaoapi.application.dto.auth.*;
import br.com.starprotecaoai.starprotecaoapi.application.service.AuthService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request,
            @RequestHeader("X-Tenant-ID") UUID tenantId) {
        return ResponseEntity.ok(authService.login(request, tenantId));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refresh(request));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
```

### File: `api/controller/TenantController.java`

```java
package br.com.starprotecaoai.starprotecaoapi.api.controller;

import br.com.starprotecaoai.starprotecaoapi.application.dto.tenant.*;
import br.com.starprotecaoai.starprotecaoapi.application.service.TenantService;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.*;
import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
@Tag(name = "Tenants")
public class TenantController {

    private final TenantService tenantService;

    @PostMapping
    public ResponseEntity<TenantResponse> create(
            @Valid @RequestBody CreateTenantRequest request,
            @AuthenticationPrincipal Claims claims) {
        UUID ownerId = JwtTokenProvider.extractUserId(claims);
        TenantResponse response = tenantService.create(request, ownerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/me")
    public ResponseEntity<List<TenantResponse>> getMyTenants(
            @AuthenticationPrincipal Claims claims) {
        UUID userId = JwtTokenProvider.extractUserId(claims);
        return ResponseEntity.ok(tenantService.findAllForUser(userId));
    }

    @GetMapping("/{tenantId}")
    public ResponseEntity<TenantResponse> getById(@PathVariable UUID tenantId) {
        tenantService.assertCurrentUserBelongsTo(tenantId);
        return ResponseEntity.ok(tenantService.findById(tenantId));
    }

    @PutMapping("/{tenantId}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<TenantResponse> update(
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantRequest request) {
        tenantService.assertCurrentUserBelongsTo(tenantId);
        return ResponseEntity.ok(tenantService.update(tenantId, request));
    }

    @DeleteMapping("/{tenantId}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<Void> delete(@PathVariable UUID tenantId) {
        tenantService.assertCurrentUserBelongsTo(tenantId);
        tenantService.softDelete(tenantId);
        return ResponseEntity.noContent().build();
    }
}
```

---

## 8. Build Sequence — Phased Implementation Checklist

### Phase 1: Foundation (no business logic)

- [ ] Add JJWT dependencies to `build.gradle.kts` (jjwt-api, jjwt-impl, jjwt-jackson at version 0.12.6)
- [ ] Add JWT properties to `application-dev.properties` and `application-prod.properties`
- [ ] Create `config/JwtConfig.java` with `@ConfigurationProperties(prefix = "app.jwt")`
- [ ] Create `domain/entity/BaseEntity.java` with `@MappedSuperclass`
- [ ] Create `domain/enums/TenantRole.java`
- [ ] Create all 6 entity classes: `User`, `Tenant`, `Unit`, `UserTenantRole`, `UserUnitAssignment`, `RefreshToken`
- [ ] Create all 6 Flyway migration scripts in `src/main/resources/db/migration/` (V1-V7)
- [ ] Verify Flyway runs cleanly against local PostgreSQL

### Phase 2: Security Infrastructure

- [ ] Create `infrastructure/security/TenantContextHolder.java`
- [ ] Create `infrastructure/security/JwtTokenProvider.java`
- [ ] Create `infrastructure/security/JwtAuthenticationFilter.java`
- [ ] Create `infrastructure/security/TenantResolutionFilter.java`
- [ ] Create `config/SecurityConfig.java` (public endpoints + filter chain)
- [ ] Create `config/CorsConfig.java`
- [ ] Create `config/ApplicationConfig.java` (PasswordEncoder bean)
- [ ] Create `config/OpenApiConfig.java`
- [ ] Verify `/swagger-ui` loads and auth endpoints are public

### Phase 3: Exception Handling & DTOs

- [ ] Create all 5 custom exception classes in `infrastructure/exception/`
- [ ] Create `infrastructure/exception/GlobalExceptionHandler.java`
- [ ] Create `application/dto/common/ErrorResponse.java` and `PageResponse.java` (generic `record`)
- [ ] Create `application/dto/auth/` records: `LoginRequest`, `RegisterRequest`, `AuthResponse`, `RefreshTokenRequest`
- [ ] Create `application/dto/tenant/` records
- [ ] Create `application/dto/user/` records
- [ ] Create `application/dto/unit/` records

### Phase 4: Repositories

- [ ] Create `domain/repository/UserRepository.java` with `findByEmail`
- [ ] Create `domain/repository/TenantRepository.java` with `findBySlug`
- [ ] Create `domain/repository/UnitRepository.java` with `findByIdAndTenantId`, `findAllByTenantId`
- [ ] Create `domain/repository/UserTenantRoleRepository.java` with `findByUserIdAndTenantIdAndActiveTrue`, `revokeAllByUserIdAndTenantId`
- [ ] Create `domain/repository/UserUnitAssignmentRepository.java` with `findUnitIdsByUserIdAndTenantId`
- [ ] Create `domain/repository/RefreshTokenRepository.java` with `findByTokenHashAndRevokedFalse`

### Phase 5: Services & Controllers

- [ ] Create `application/service/AuthService.java` (login, refresh, logout)
- [ ] Create `api/controller/AuthController.java`
- [ ] Create `application/service/TenantService.java` (CRUD + membership assertion)
- [ ] Create `api/controller/TenantController.java`
- [ ] Create `application/service/UserService.java` (create, update, remove from tenant)
- [ ] Create `api/controller/UserController.java`
- [ ] Create `application/service/UnitService.java` (CRUD within tenant)
- [ ] Create `api/controller/UnitController.java`
- [ ] Create `application/service/UserUnitService.java` (assign/remove)
- [ ] Create `api/controller/UserUnitController.java`

### Phase 6: Testing

- [ ] Update `TestcontainersConfiguration.java` to use `postgres:17` image (matches prod)
- [ ] Write `AuthControllerTest` — integration test for login/refresh/logout flow
- [ ] Write `TenantIsolationTest` — verify user from tenant A cannot access tenant B data
- [ ] Write `RoleAccessTest` — verify SELLER cannot call ADMIN-only endpoints

---

## 9. Critical Details

### Circular Reference: `tenants.owner_id` FK

`Tenant` references `User` (owner_id), and `UserTenantRole` references both. Since `tenants` table is created in V2 after `users` in V1, the FK from `tenants.owner_id` to `users.id` is declared inline in V2. The application-level flow is: create `User` first, then create `Tenant` with that user as owner, then create the `UserTenantRole` record (OWNER role). This avoids any circular dependency.

### Token Scope Design Decision

The access token is **tenant-scoped** — a user must log in separately per tenant, receiving a different JWT for each tenant context. This is the cleanest multi-tenant isolation approach and avoids the complexity of switching tenant context mid-session. The `X-Tenant-ID` header at login time selects which tenant context the issued JWT will carry.

### Slug Usage

The `slug` field on `Tenant` is intended for the SPA frontend to construct tenant-aware URLs (e.g., `minha-empresa.starprotecao.com.br`). It is not used for server-side tenant resolution (UUID is used instead) to avoid slug enumeration attacks.

### PageResponse Generic DTO

```java
// application/dto/common/PageResponse.java
public record PageResponse<T>(
    List<T> content,
    int page,
    int size,
    long totalElements,
    int totalPages,
    boolean last
) {
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
            page.getContent(),
            page.getNumber(),
            page.getSize(),
            page.getTotalElements(),
            page.getTotalPages(),
            page.isLast()
        );
    }
}
```

### Sentry Integration

Sentry is already in the build. The `GlobalExceptionHandler` should re-throw or capture 5xx errors. Add `sentry.dsn` to `application-prod.properties` and keep it absent in `application-dev.properties` (Sentry will be disabled automatically when DSN is missing).

### V7 Seed Data Caveat

The bcrypt hash in V7 must be pre-computed and hardcoded. Generate with:
```bash
htpasswd -bnBC 12 "" changeme | tr -d ':\n'
```
Or use a one-time Spring Boot runner in dev profile to print the hash, then paste into the migration file.

### `main` Method Visibility

The `StarProtecaoApiApplication.java` currently has `static void main` without `public`. Add `public` modifier — this is required for Spring Boot to launch correctly:
```java
public static void main(String[] args) {
    SpringApplication.run(StarProtecaoApiApplication.class, args);
}
```
