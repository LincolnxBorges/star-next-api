import { test, expect, APIRequestContext } from "@playwright/test";
import {
  API_URL,
  TENANT_ID,
  UNIT_ID,
  SKIP_WITHOUT_EXTERNAL_APIS,
  loginAsPlatformAdmin,
  authHeaders,
} from "./helpers";

/**
 * Gate de isolamento do funil de cotação público (Fase 0 da landing).
 *
 * O funil é `permitAll`: não há JWT, não há `validateAccess`. O que impede o dado de cruzar entre
 * clientes é a forma da rota — `/api/v1/public/tenants/{tenantId}/units/...` — e o service resolver a
 * unidade sempre pelo PAR `(tenantId, unit)`. Sem estes testes isso é intenção, não garantia: os casos
 * 1 e 5 são o que impede alguém de "simplificar" o gate daqui a seis meses, e o caso 2 trava a
 * regressão do bug que existia em produção (slug resolvido sem tenant).
 *
 * Roda contra o ambiente local/efêmero (ver `helpers.ts`) — cria tenants e unidades de propósito.
 */
test.describe("Funil público — isolamento entre tenants", () => {
  let adminToken: string;
  const createdTenantIds: string[] = [];
  const createdUnits: Array<{ tenantId: string; unitId: string }> = [];

  async function createTenant(request: APIRequestContext, name: string): Promise<string> {
    const res = await request.post(`${API_URL}/api/v1/admin/tenants`, {
      headers: authHeaders(adminToken),
      data: { name, primaryColor: "#123456" },
    });
    expect(res.status()).toBe(201);
    const tenant = await res.json();
    createdTenantIds.push(tenant.id);
    return tenant.id;
  }

  /** O slug é derivado do nome e só é único POR TENANT — "Matriz" vira `matriz` em todos eles. */
  async function createUnit(
    request: APIRequestContext,
    tenantId: string,
    name = "Matriz"
  ): Promise<{ id: string; slug: string }> {
    const res = await request.post(`${API_URL}/api/v1/tenants/${tenantId}/units`, {
      headers: authHeaders(adminToken),
      data: { name, address: "Rua E2E, 1", city: "Sorocaba", state: "SP" },
    });
    expect(res.status()).toBe(201);
    const unit = await res.json();
    createdUnits.push({ tenantId, unitId: unit.id });
    return { id: unit.id, slug: unit.slug };
  }

  test.beforeAll(async ({ request }) => {
    adminToken = await loginAsPlatformAdmin(request);
  });

  test.afterAll(async ({ request }) => {
    // Unidades ANTES dos tenants, e não só os tenants: desativar a operadora não desativa as filiais,
    // e cada teste daqui cria mais uma "Matriz". Elas sobreviviam ativas e se acumulavam a cada
    // rodada — inofensivo para o funil atual, que resolve pelo par (tenantId, unit) exigindo
    // `t.active`, mas veneno para qualquer finder que olhe só o slug: nove "matriz" ativas viram
    // IncorrectResultSizeDataAccessException, ou seja, 500 numa rota pública.
    //
    // A ordem importa: com o tenant já desativado, a rota da unidade deixa de resolver.
    for (const { tenantId, unitId } of createdUnits) {
      await request.delete(`${API_URL}/api/v1/tenants/${tenantId}/units/${unitId}`, {
        headers: authHeaders(adminToken),
      });
    }

    // Não deixa tenant de teste ativo para trás — tenant ativo com domínio entra na allowlist de CORS.
    for (const tenantId of createdTenantIds) {
      await request.delete(`${API_URL}/api/v1/admin/tenants/${tenantId}`, {
        headers: authHeaders(adminToken),
      });
    }
  });

  // Caso 1 ------------------------------------------------------------------------------------
  test("unitId do tenant A com tenantId do tenant B devolve 404, não 200", async ({ request }) => {
    const tenantA = await createTenant(request, `E2E Iso A ${Date.now()}`);
    const tenantB = await createTenant(request, `E2E Iso B ${Date.now()}`);
    const unitA = await createUnit(request, tenantA);

    // A unidade existe e está ativa; o que a torna inalcançável é não pertencer ao tenant do path.
    // Antes do gate G1 isto criava cotação na unidade de outro cliente a partir de um UUID vazado.
    const lookup = await request.post(
      `${API_URL}/api/v1/public/tenants/${tenantB}/units/${unitA.id}/vehicles/lookup`,
      { data: { plate: "ABC1D23", clientCategory: "LEVE", usageType: "PARTICULAR" } }
    );
    expect(lookup.status()).toBe(404);

    const quotation = await request.post(
      `${API_URL}/api/v1/public/tenants/${tenantB}/units/${unitA.id}/quotations`,
      {
        data: {
          customerName: "Injeção Cross-Tenant",
          customerPhone: "11999998888",
          cep: "01001000",
          street: "Rua A",
          number: "1",
          neighborhood: "Centro",
          city: "São Paulo",
          state: "SP",
          plate: "ABC1D23",
          usageType: "PARTICULAR",
        },
      }
    );
    expect(quotation.status()).toBe(404);

    // Sanidade: o par correto continua resolvendo — o gate barra o cruzamento, não o funil.
    const ok = await request.get(
      `${API_URL}/api/v1/public/tenants/${tenantA}/units/slug/${unitA.slug}`
    );
    expect(ok.status()).toBe(200);
  });

  // Caso 2 ------------------------------------------------------------------------------------
  test("dois tenants com slug 'matriz': cada um resolve a sua, sem 500", async ({ request }) => {
    const tenantA = await createTenant(request, `E2E Slug A ${Date.now()}`);
    const tenantB = await createTenant(request, `E2E Slug B ${Date.now()}`);
    const unitA = await createUnit(request, tenantA);
    const unitB = await createUnit(request, tenantB);

    expect(unitA.slug).toBe("matriz");
    expect(unitB.slug).toBe("matriz");

    const resA = await request.get(`${API_URL}/api/v1/public/tenants/${tenantA}/units/slug/matriz`);
    const resB = await request.get(`${API_URL}/api/v1/public/tenants/${tenantB}/units/slug/matriz`);

    // O bug antigo dava 500 (IncorrectResultSizeDataAccessException) quando as duas estavam ativas,
    // ou resolvia para o tenant errado em silêncio quando só uma estava.
    expect(resA.status()).toBe(200);
    expect(resB.status()).toBe(200);

    const bodyA = await resA.json();
    const bodyB = await resB.json();
    expect(bodyA.unit.id).toBe(unitA.id);
    expect(bodyA.tenant.id).toBe(tenantA);
    expect(bodyB.unit.id).toBe(unitB.id);
    expect(bodyB.tenant.id).toBe(tenantB);
    expect(bodyA.unit.id).not.toBe(bodyB.unit.id);
  });

  // Caso 3 ------------------------------------------------------------------------------------
  test("unidade de tenant INATIVO devolve 404", async ({ request }) => {
    const tenantId = await createTenant(request, `E2E Tenant Inativo ${Date.now()}`);
    const unit = await createUnit(request, tenantId);

    // Antes do gate, `tenant.active` não era verificado neste caminho: operadora suspensa continuava
    // captando lead.
    const before = await request.get(
      `${API_URL}/api/v1/public/tenants/${tenantId}/units/slug/${unit.slug}`
    );
    expect(before.status()).toBe(200);

    const deactivate = await request.delete(`${API_URL}/api/v1/admin/tenants/${tenantId}`, {
      headers: authHeaders(adminToken),
    });
    expect(deactivate.status()).toBe(204);

    const after = await request.get(
      `${API_URL}/api/v1/public/tenants/${tenantId}/units/slug/${unit.slug}`
    );
    expect(after.status()).toBe(404);

    const lookup = await request.post(
      `${API_URL}/api/v1/public/tenants/${tenantId}/units/${unit.id}/vehicles/lookup`,
      { data: { plate: "ABC1D23", clientCategory: "LEVE", usageType: "PARTICULAR" } }
    );
    expect(lookup.status()).toBe(404);
  });

  // Caso 4 ------------------------------------------------------------------------------------
  test("unidade DESATIVADA devolve 404 nos três endpoints", async ({ request }) => {
    const tenantId = await createTenant(request, `E2E Unidade Inativa ${Date.now()}`);
    const unit = await createUnit(request, tenantId, "Filial Desativada");

    const deactivate = await request.delete(
      `${API_URL}/api/v1/tenants/${tenantId}/units/${unit.id}`,
      { headers: authHeaders(adminToken) }
    );
    expect(deactivate.status()).toBe(204);

    // Desativar a filial fecha o funil — é comportamento de produto, não acidente.
    const bySlug = await request.get(
      `${API_URL}/api/v1/public/tenants/${tenantId}/units/slug/${unit.slug}`
    );
    expect(bySlug.status()).toBe(404);

    const lookup = await request.post(
      `${API_URL}/api/v1/public/tenants/${tenantId}/units/${unit.id}/vehicles/lookup`,
      { data: { plate: "ABC1D23", clientCategory: "LEVE", usageType: "PARTICULAR" } }
    );
    expect(lookup.status()).toBe(404);

    const quotation = await request.post(
      `${API_URL}/api/v1/public/tenants/${tenantId}/units/${unit.id}/quotations`,
      {
        data: {
          customerName: "Lead em filial fechada",
          customerPhone: "11999998888",
          cep: "01001000",
          street: "Rua A",
          number: "1",
          neighborhood: "Centro",
          city: "São Paulo",
          state: "SP",
          plate: "ABC1D23",
          usageType: "PARTICULAR",
        },
      }
    );
    expect(quotation.status()).toBe(404);
  });

  // Caso 5 ------------------------------------------------------------------------------------
  test("preço injetado no payload é ignorado; o servidor reautoriza", async ({ request }) => {
    // Depende do lookup real da placa (PowerCRM + WDAPI FIPE) — é justamente o recálculo que se quer provar.
    test.skip(SKIP_WITHOUT_EXTERNAL_APIS.condition, SKIP_WITHOUT_EXTERNAL_APIS.reason);

    const res = await request.post(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
      {
        data: {
          customerName: "E2E Preço Injetado",
          customerEmail: `e2e.preco.${Date.now()}@test.com`,
          customerPhone: "91999000111",
          cep: "68501000",
          street: "Rua E2E",
          number: "1",
          neighborhood: "Centro",
          city: "Parauapebas",
          state: "PA",
          plate: "LOM7050",
          usageType: "PARTICULAR",
          clientCategory: "LEVE",
          // Campos que o PublicQuotationRequest não tem. Se um dia alguém os adicionar ao DTO sem
          // reautorizar no servidor, este teste quebra — que é o ponto.
          monthlyFee: 0.01,
          adesao: 0.01,
          adesaoComDesconto: 0.01,
          fipeValue: 1,
        },
      }
    );

    expect(res.status()).toBe(201);
    const body = await res.json();
    expect(body.outcome).toBe("COTACAO");
    expect(body.quotation.status).toBe("PENDING");
    expect(Number(body.quotation.pricing.monthlyFee)).toBeGreaterThan(1);
    expect(Number(body.quotation.pricing.adesao)).toBeGreaterThan(1);
    expect(Number(body.quotation.vehicle.fipeValue)).toBeGreaterThan(1);
  });

  // Caso 6 ------------------------------------------------------------------------------------
  test("campo acima do limite da coluna devolve 400 com o nome do campo, não 409", async ({
    request,
  }) => {
    // SEM test.skip de APIs externas — de propósito. O endpoint é anônimo e o lookup de placa gasta
    // duas APIs pagas por chamada; enquanto os campos de texto livre não tinham teto, um payload
    // gigante atravessava o @Valid, QUEIMAVA as duas APIs e só então estourava 409 no insert. Este
    // teste passar sem as APIs externas configuradas é a prova de ponta a ponta de que o corte
    // acontece antes delas.
    for (const [field, value] of [
      ["customerName", "x".repeat(1000)],
      // city sai de customer_addresses (VARCHAR(100)), não de leads (255): o teto é o menor dos dois
      // destinos, senão o limite efetivo dependeria do resultado do lookup.
      ["city", "x".repeat(101)],
      // O caso benigno, que é o mais comum: UF digitada por extenso.
      ["state", "SPO"],
    ] as const) {
      const res = await request.post(
        `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
        {
          data: {
            customerName: "E2E Limite de Campo",
            customerEmail: `e2e.limite.${Date.now()}@test.com`,
            customerPhone: "91999000111",
            cep: "68501000",
            street: "Rua E2E",
            number: "1",
            neighborhood: "Centro",
            city: "Parauapebas",
            state: "PA",
            plate: "LOM7050",
            usageType: "PARTICULAR",
            [field]: value,
          },
        }
      );

      expect(res.status(), `campo ${field}`).toBe(400);
      expect(JSON.stringify(await res.json())).toContain(field);
    }
  });

  // Caso 7 ------------------------------------------------------------------------------------
  test("formato inválido é recusado pelo servidor, não só pelo formulário", async ({ request }) => {
    // As mesmas regras já rodavam no zod da landing — e em lugar nenhum do servidor. Quem chama a
    // API direto não executa JavaScript, e uma placa inválida ainda ia ao lookup queimar as duas
    // APIs pagas. Este teste chama a API SEM passar pelo formulário, que é o ponto.
    for (const [field, value] of [
      ["plate", "XX"], // não casa AAA0000 nem AAA0A00
      ["customerPhone", "999998888"], // 9 dígitos: telefone inutilizável
      ["cep", "1800000"], // 7 dígitos
      ["state", "XX"], // 2 letras, mas não é UF nenhuma — aqui o servidor é mais estrito que a landing
    ] as const) {
      const res = await request.post(
        `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
        {
          data: {
            customerName: "E2E Formato",
            customerEmail: `e2e.formato.${Date.now()}@test.com`,
            customerPhone: "91999000111",
            cep: "68501000",
            street: "Rua E2E",
            number: "1",
            neighborhood: "Centro",
            city: "Parauapebas",
            state: "PA",
            plate: "LOM7050",
            usageType: "PARTICULAR",
            [field]: value,
          },
        }
      );

      expect(res.status(), `campo ${field}`).toBe(400);
      expect(JSON.stringify(await res.json())).toContain(field);
    }
  });

  // Regressão do G2 --------------------------------------------------------------------------
  test("a rota pública antiga, sem tenant, não existe mais", async ({ request }) => {
    // `findBySlugAndActive` foi deletado do UnitRepository; a rota que o consumia tinha que sumir
    // junto, senão o finder ambíguo volta pela porta dos fundos.
    const res = await request.get(`${API_URL}/api/v1/public/units/slug/matriz`);
    expect(res.status()).toBe(404);
  });
});
