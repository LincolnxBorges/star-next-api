import { test, expect } from "@playwright/test";
import {
  API_URL,
  TENANT_ID,
  UNIT_ID,
  SKIP_WITHOUT_EXTERNAL_APIS,
  loginAsOwner,
  loginAsSeller,
  authHeaders,
} from "./helpers";

// Veículo das cotações do painel. O preço NÃO vem do corpo: o servidor usa a regra de preço da
// unidade (categoria + faixa FIPE) e calcula a adesão com a taxa do tenant (Fase 3 do plano de
// precificação). Por isso a suíte garante uma regra cobrindo esta FIPE antes de cotar.
const FIPE = 19811;
// FIPE dentro do limite NORMAL e fora de qualquer regra: cenário "sem regra de preço".
const FIPE_SEM_REGRA = 179000;

type Rule = { category: string; rangeMin: number; rangeMax: number; monthlyFee: number; active: boolean };

function pricingRulesUrl() {
  return `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/pricing-rules`;
}

function covers(rule: Rule, fipe: number) {
  return rule.active && rule.category === "NORMAL"
    && Number(rule.rangeMin) <= fipe && fipe < Number(rule.rangeMax);
}

function quotationPayload(fipeValue: number, extra: Record<string, unknown> = {}) {
  return {
    customerName: "Cliente E2E",
    customerEmail: `quote.${Date.now()}.${Math.random().toString(36).slice(2, 8)}@test.com`,
    customerPhone: "91999222333",
    customerAddress: {
      cep: "68501000", street: "Rua", number: "1",
      neighborhood: "Centro", city: "Parauapebas", state: "PA",
    },
    plate: "LOM7050", brand: "VW", model: "GOL", year: "2003",
    fipeValue, fipeCode: "005348-6",
    category: "NORMAL", usageType: "PARTICULAR",
    ...extra,
  };
}

test.describe("Quotation Flow", () => {
  let ownerToken: string;
  let rule: Rule;
  let adhesionRate: number;
  let rules: Rule[];

  test.beforeAll(async ({ request }) => {
    ownerToken = await loginAsOwner(request);

    const list = await request.get(pricingRulesUrl(), { headers: authHeaders(ownerToken) });
    expect(list.status()).toBe(200);
    rules = await list.json();
    const existing = rules.find((r) => covers(r, FIPE));
    if (existing) {
      rule = existing;
    } else {
      const created = await request.post(pricingRulesUrl(), {
        headers: authHeaders(ownerToken),
        data: { category: "NORMAL", rangeMin: 15000, rangeMax: 25000, monthlyFee: 189.9, participationQuota: 1500 },
      });
      expect(created.status()).toBe(201);
      rule = await created.json();
      rules.push(rule);
    }

    const settings = await request.get(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/pricing-settings`, { headers: authHeaders(ownerToken) });
    expect(settings.status()).toBe(200);
    adhesionRate = Number((await settings.json()).adhesionRate);
  });

  async function createSeller(request: import("@playwright/test").APIRequestContext, name: string) {
    const email = `seller.${name.toLowerCase().replace(/\s+/g, ".")}.${Date.now()}@example.com`;
    const res = await request.post(`${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/sellers`, {
      headers: authHeaders(ownerToken),
      data: { name, email, password: "Test123456", cargo: "Vendedor" },
    });
    expect(res.status()).toBe(201);
    return loginAsSeller(request, email, "Test123456");
  }

  test("lookup veículo com LEVE retorna NORMAL como VehicleCategory", async ({ request }) => {
    test.skip(SKIP_WITHOUT_EXTERNAL_APIS.condition, SKIP_WITHOUT_EXTERNAL_APIS.reason);
    const res = await request.post(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/vehicles/lookup`,
      {
        data: { plate: "LOM7050", clientCategory: "LEVE", usageType: "PARTICULAR" },
      }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.success).toBe(true);
    expect(body.vehicle.category).toBe("NORMAL");
    expect(body.pricing.monthlyFee).toBeGreaterThan(0);
  });

  test("lookup veículo inexistente retorna erro amigável", async ({ request }) => {
    test.skip(SKIP_WITHOUT_EXTERNAL_APIS.condition, SKIP_WITHOUT_EXTERNAL_APIS.reason);
    const res = await request.post(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/vehicles/lookup`,
      {
        data: { plate: "OVC9967", clientCategory: "LEVE", usageType: "PARTICULAR" },
      }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.success).toBe(false);
    expect(body.error).toBeTruthy();
  });

  test("cotação pública (landing) cria e distribui por round-robin", async ({ request }) => {
    // O endpoint revalida a placa do payload via PowerCRM antes de criar a
    // cotação, então também depende de credencial externa.
    test.skip(SKIP_WITHOUT_EXTERNAL_APIS.condition, SKIP_WITHOUT_EXTERNAL_APIS.reason);
    const res = await request.post(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
      {
        data: {
          customerName: "E2E Lead",
          customerEmail: `e2e.lead.${Date.now()}@test.com`,
          customerPhone: "91999000111",
          cep: "68501000",
          street: "Rua E2E",
          number: "1",
          complement: null,
          neighborhood: "Centro",
          city: "Parauapebas",
          state: "PA",
          plate: "LOM7050",
          brand: "VW",
          model: "GOL",
          year: "2003",
          fipeValue: 19811,
          fipeCode: "005348-6",
          category: "NORMAL",
          usageType: "PARTICULAR",
          monthlyFee: 150,
          adesao: 300,
          adesaoComDesconto: 250,
        },
      }
    );
    expect(res.status()).toBe(201);
    const body = await res.json();
    // Duas saídas legítimas no passo 3; aqui o lookup deu certo, então é COTACAO.
    expect(body.outcome).toBe("COTACAO");
    expect(body.quotation.status).toBe("PENDING");
    expect(body.quotation.seller).toBeTruthy();
    expect(body.quotation.seller.name).toBeTruthy();
  });

  test("seller cria cotação e fica atribuída a ele mesmo", async ({ request }) => {
    const sellerToken = await createSeller(request, "Quotation Seller");

    const res = await request.post(`${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`, {
      headers: authHeaders(sellerToken),
      data: quotationPayload(FIPE),
    });
    expect(res.status()).toBe(201);
    const body = await res.json();
    expect(body.seller.name).toBe("Quotation Seller");
  });

  test("seller não define o preço: mensalidade da regra e adesão do servidor", async ({ request }) => {
    const sellerToken = await createSeller(request, "Forged Price Seller");

    // Preço forjado no corpo — `adesao` nem é mais campo do request; o Jackson ignora.
    const res = await request.post(`${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`, {
      headers: authHeaders(sellerToken),
      data: quotationPayload(FIPE, { monthlyFee: 1, participationQuota: 0, adesao: 0, adesaoComDesconto: 0 }),
    });
    expect(res.status()).toBe(201);
    const { pricing } = await res.json();
    expect(Number(pricing.monthlyFee)).toBeCloseTo(Number(rule.monthlyFee), 2);
    expect(Number(pricing.adesao)).toBeCloseTo((FIPE * adhesionRate) / 100, 2);
    expect(Number(pricing.adhesionRate)).toBeCloseTo(adhesionRate, 2);
  });

  test("seller sem regra de preço para o veículo recebe 400", async ({ request }) => {
    test.skip(rules.some((r) => covers(r, FIPE_SEM_REGRA)),
      `Há regra NORMAL ativa cobrindo FIPE ${FIPE_SEM_REGRA} nesta unidade`);
    const sellerToken = await createSeller(request, "No Rule Seller");

    const res = await request.post(`${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`, {
      headers: authHeaders(sellerToken),
      data: quotationPayload(FIPE_SEM_REGRA, { monthlyFee: 150 }),
    });
    expect(res.status()).toBe(400);
  });

  test("owner sem regra de preço informa a mensalidade manualmente", async ({ request }) => {
    test.skip(rules.some((r) => covers(r, FIPE_SEM_REGRA)),
      `Há regra NORMAL ativa cobrindo FIPE ${FIPE_SEM_REGRA} nesta unidade`);

    const res = await request.post(`${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`, {
      headers: authHeaders(ownerToken),
      data: quotationPayload(FIPE_SEM_REGRA, { monthlyFee: 420 }),
    });
    expect(res.status()).toBe(201);
    const { pricing } = await res.json();
    expect(Number(pricing.monthlyFee)).toBeCloseTo(420, 2);
    expect(Number(pricing.adesao)).toBeCloseTo((FIPE_SEM_REGRA * adhesionRate) / 100, 2);
  });

  test("seller pode atualizar status de cotação", async ({ request }) => {
    const sellerToken = await createSeller(request, "Status Seller");

    const createRes = await request.post(`${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`, {
      headers: authHeaders(sellerToken),
      data: quotationPayload(FIPE),
    });
    expect(createRes.status()).toBe(201);
    const quotation = await createRes.json();

    const res = await request.put(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations/${quotation.id}/status`,
      {
        headers: authHeaders(sellerToken),
        data: { status: "APPROVED" },
      }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.status).toBe("APPROVED");
  });
});
