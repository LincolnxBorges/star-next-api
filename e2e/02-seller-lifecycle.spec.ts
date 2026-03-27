import { test, expect } from "@playwright/test";
import { API_URL, TENANT_ID, UNIT_ID, loginAsOwner, loginAsSeller, authHeaders } from "./helpers";

test.describe("Seller Lifecycle", () => {
  const uniqueEmail = `seller.e2e.${Date.now()}@example.com`;
  let sellerId: string;
  let ownerToken: string;

  test.beforeAll(async ({ request }) => {
    ownerToken = await loginAsOwner(request);
  });

  test("criar vendedor vinculado à unidade", async ({ request }) => {
    const res = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/sellers`,
      {
        headers: authHeaders(ownerToken),
        data: {
          name: "E2E Seller",
          email: uniqueEmail,
          password: "Test123456",
          cargo: "Consultor",
        },
      }
    );
    expect(res.status()).toBe(201);
    const body = await res.json();
    sellerId = body.id;

    expect(body.status).toBe("ACTIVE");
    expect(body.unitIds).toContain(UNIT_ID);
    expect(body.name).toBe("E2E Seller");
  });

  test("vendedor aparece na lista da unidade", async ({ request }) => {
    const res = await request.get(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/sellers`,
      { headers: authHeaders(ownerToken) }
    );
    expect(res.status()).toBe(200);
    const sellers = await res.json();
    const found = sellers.find((s: any) => s.id === sellerId);
    expect(found).toBeTruthy();
    expect(found.email).toBe(uniqueEmail);
  });

  test("vendedor consegue fazer login", async ({ request }) => {
    const res = await request.post(`${API_URL}/api/v1/auth/login`, {
      data: { email: uniqueEmail, password: "Test123456", tenantId: TENANT_ID },
    });
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.role).toBe("SELLER");
    expect(body.tenantId).toBe(TENANT_ID);
  });

  test("desativar vendedor", async ({ request }) => {
    const res = await request.patch(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/sellers/${sellerId}/status`,
      {
        headers: authHeaders(ownerToken),
        data: { status: "INACTIVE", reason: "Teste E2E" },
      }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.status).toBe("INACTIVE");
  });

  test("reativar vendedor", async ({ request }) => {
    const res = await request.patch(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/sellers/${sellerId}/status`,
      {
        headers: authHeaders(ownerToken),
        data: { status: "ACTIVE" },
      }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.status).toBe("ACTIVE");
  });
});
