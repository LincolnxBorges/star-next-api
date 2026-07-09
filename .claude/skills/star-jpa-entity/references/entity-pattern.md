# Entity Pattern (Star Next backend)

Padrão real observado em `quotation/domain/entity/Quotation.java`. Reproduza a estrutura.

## Classe base (não redeclarar)

`shared/domain/BaseEntity.java` já fornece, via `@MappedSuperclass`:

```java
@Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private OffsetDateTime createdAt;
@UpdateTimestamp  @Column(name = "updated_at", nullable = false) private OffsetDateTime updatedAt;
```

Toda entidade `extends BaseEntity`. Nunca redeclare esses três campos.

## Esqueleto de entidade

```java
package br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.enums.<Enum>;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "<tabela_snake_plural>")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class <Entity> extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private <Enum> status = <Enum>.<VALOR_INICIAL>;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "due_date", nullable = false)
    private OffsetDateTime dueDate;

    private String description;   // coluna igual ao nome do campo, nullable por omissão
}
```

## Convenções

- **Relacionamentos** sempre `@ManyToOne(fetch = FetchType.LAZY)` com `@JoinColumn(name = "<x>_id", ...)`.
  Cuidado com LAZY fora de transação (`open-in-view=false`).
- **Enums** persistidos como `@Enumerated(EnumType.STRING)` + `@Column(length = N)`.
- **Defaults** via `@Builder.Default` (senão o builder ignora a inicialização).
- **Decimais monetários**: `precision` 10–12, `scale` 2.
- **Nome de coluna** diferente do campo → `@Column(name = "snake_case")`; igual → pode omitir.
- **`nullable = false`** para campos obrigatórios (tem que bater com `NOT NULL` na migration).

## Enum de domínio

`quotation/domain/enums/QuotationStatus.java` — simples, sem construtor:

```java
package br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.enums;

public enum <Enum> {
    VALOR_A,
    VALOR_B,
    VALOR_C
}
```

## Teste (JUnit 5 + AssertJ, POJO puro)

```java
package br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.entity;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.assertThat;

class <Entity>Test {

    @Test
    void buildsWithAllFieldsAndDefaults() {
        var e = <Entity>.builder()
            .amount(new BigDecimal("100.00"))
            .build();

        assertThat(e.getAmount()).isEqualByComparingTo("100.00");
        assertThat(e.getStatus()).isEqualTo(<Enum>.<VALOR_INICIAL>); // @Builder.Default
    }
}
```
