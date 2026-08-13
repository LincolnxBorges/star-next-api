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

test.describe("Quotation Flow", () => {
  let ownerToken: string;

  test.beforeAll(async ({ request }) => {
    ownerToken = await loginAsOwner(request);
  });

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
    // Criar seller
    const email = `seller.quotation.${Date.now()}@example.com`;
    const createRes = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/sellers`,
      {
        headers: authHeaders(ownerToken),
        data: { name: "Quotation Seller", email, password: "Test123456", cargo: "Vendedor" },
      }
    );
    expect(createRes.status()).toBe(201);
    const seller = await createRes.json();

    // Login como seller
    const sellerToken = await loginAsSeller(request, email, "Test123456");

    // Criar cotação como seller
    const res = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
      {
        headers: authHeaders(sellerToken),
        data: {
          customerName: "Cliente do Seller E2E",
          customerEmail: `seller.client.${Date.now()}@test.com`,
          customerPhone: "91999222333",
          customerAddress: {
            cep: "68501000", street: "Rua", number: "1",
            neighborhood: "Centro", city: "Parauapebas", state: "PA",
          },
          plate: "LOM7050", brand: "VW", model: "GOL", year: "2003",
          fipeValue: 19811, fipeCode: "005348-6",
          category: "NORMAL", usageType: "PARTICULAR",
          monthlyFee: 150, adesao: 300, adesaoComDesconto: 250,
        },
      }
    );
    expect(res.status()).toBe(201);
    const body = await res.json();
    expect(body.seller.name).toBe("Quotation Seller");
  });

  test("seller pode atualizar status de cotação", async ({ request }) => {
    // Criar seller + cotação
    const email = `seller.status.${Date.now()}@example.com`;
    await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/sellers`,
      {
        headers: authHeaders(ownerToken),
        data: { name: "Status Seller", email, password: "Test123456", cargo: "Vendedor" },
      }
    );
    const sellerToken = await loginAsSeller(request, email, "Test123456");

    const createRes = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
      {
        headers: authHeaders(sellerToken),
        data: {
          customerName: "Status Test",
          customerEmail: `status.${Date.now()}@test.com`,
          customerPhone: "91999333444",
          customerAddress: {
            cep: "68501000", street: "Rua", number: "1",
            neighborhood: "Centro", city: "Parauapebas", state: "PA",
          },
          plate: "LOM7050", brand: "VW", model: "GOL", year: "2003",
          fipeValue: 19811, fipeCode: "005348-6",
          category: "NORMAL", usageType: "PARTICULAR",
          monthlyFee: 150, adesao: 300, adesaoComDesconto: 250,
        },
      }
    );
    const quotation = await createRes.json();

    // Seller atualiza status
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
