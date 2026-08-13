import { test, expect } from "@playwright/test";
import {
  API_URL,
  TENANT_ID,
  UNIT_ID,
  SKIP_WITHOUT_EXTERNAL_APIS,
  loginAsOwner,
  authHeaders,
} from "./helpers";

test.describe("Blacklist", () => {
  let ownerToken: string;
  let blacklistEntryId: string;

  test.beforeAll(async ({ request }) => {
    ownerToken = await loginAsOwner(request);
  });

  test("adicionar marca/modelo na blacklist", async ({ request }) => {
    const res = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/blacklist`,
      {
        headers: authHeaders(ownerToken),
        data: { brand: "E2E_TEST_BRAND", model: "E2E_MODEL", reason: "Teste E2E" },
      }
    );
    expect(res.status()).toBe(201);
    const body = await res.json();
    blacklistEntryId = body.id;
    expect(body.brand).toBe("E2E_TEST_BRAND");
    expect(body.active).toBe(true);
  });

  test("listar blacklist inclui entrada criada", async ({ request }) => {
    const res = await request.get(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/blacklist`,
      { headers: authHeaders(ownerToken) }
    );
    expect(res.status()).toBe(200);
    // O endpoint devolve Page<BlacklistEntryResponse>, não um array.
    const page = await res.json();
    const found = page.content.find((e: any) => e.id === blacklistEntryId);
    expect(found).toBeTruthy();
  });

  test("lookup de veículo blacklisted retorna BLACKLISTED", async ({ request }) => {
    test.skip(SKIP_WITHOUT_EXTERNAL_APIS.condition, SKIP_WITHOUT_EXTERNAL_APIS.reason);
    // Adicionar HONDA CB 650F na blacklist temporariamente
    const addRes = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/blacklist`,
      {
        headers: authHeaders(ownerToken),
        data: { brand: "HONDA", model: "CB 650F", reason: "E2E Blacklist Test" },
      }
    );
    const entry = await addRes.json();

    // Lookup
    const lookupRes = await request.post(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/vehicles/lookup`,
      { data: { plate: "QEY3A47", clientCategory: "MOTO", usageType: "PARTICULAR" } }
    );
    const body = await lookupRes.json();
    expect(body.success).toBe(false);
    expect(body.error).toBe("BLACKLISTED");

    // Cleanup
    await request.delete(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/blacklist/${entry.id}`,
      { headers: authHeaders(ownerToken) }
    );
  });

  test.afterAll(async ({ request }) => {
    // Cleanup test entry
    if (blacklistEntryId) {
      await request.delete(
        `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/blacklist/${blacklistEntryId}`,
        { headers: authHeaders(ownerToken) }
      );
    }
  });
});
