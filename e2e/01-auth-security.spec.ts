import { test, expect } from "@playwright/test";
import {
  API_URL,
  TENANT_ID,
  OWNER_EMAIL,
  loginAsOwner,
  loginAsSeller,
  authHeaders,
} from "./helpers";

test.describe("Auth & Security", () => {
  test("login sem tenantId retorna mensagem genérica (não expõe lógica interna)", async ({ request }) => {
    const res = await request.post(`${API_URL}/api/v1/auth/login`, {
      data: { email: "qualquer@email.com", password: "qualquer" },
    });
    expect(res.status()).toBe(401);
    const body = await res.json();
    expect(body.message).toBe("Email ou senha inválidos");
    expect(body.message).not.toContain("tenantId");
    expect(body.message).not.toContain("required");
  });

  test("login com senha errada retorna mensagem genérica", async ({ request }) => {
    const res = await request.post(`${API_URL}/api/v1/auth/login`, {
      data: { email: OWNER_EMAIL, password: "errada", tenantId: TENANT_ID },
    });
    expect(res.status()).toBe(401);
    const body = await res.json();
    expect(body.message).toBe("Email ou senha inválidos");
  });

  test("SELLER não pode acessar admin endpoints", async ({ request }) => {
    // Primeiro cria um seller para testar
    const ownerToken = await loginAsOwner(request);
    const createRes = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/d0000000-0000-0000-0000-000000000001/sellers`,
      {
        headers: authHeaders(ownerToken),
        data: {
          name: "Security Test Seller",
          email: `security.test.${Date.now()}@example.com`,
          password: "Test123456",
          cargo: "Vendedor",
        },
      }
    );
    expect(createRes.status()).toBe(201);

    const seller = await createRes.json();
    const sellerToken = await loginAsSeller(
      request,
      seller.email,
      "Test123456"
    );

    // Seller tenta acessar admin
    const adminRes = await request.get(`${API_URL}/api/v1/admin/tenants`, {
      headers: authHeaders(sellerToken),
    });
    expect(adminRes.status()).toBe(403);
  });

  test("request sem token retorna 401", async ({ request }) => {
    const res = await request.get(`${API_URL}/api/v1/tenants/${TENANT_ID}/sellers`);
    expect(res.status()).toBe(401);
  });

  test("endpoints públicos não requerem auth", async ({ request }) => {
    // A rota é escopada por tenant desde o gate G1 da landing: o slug da unidade só é único POR
    // TENANT, então resolvê-lo sem o tenant cruzava clientes. Ver e2e/06-public-funnel.spec.ts.
    const res = await request.get(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/slug/matriz`
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.unit.name).toBe("Matriz");
  });
});
