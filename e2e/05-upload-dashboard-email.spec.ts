import { test, expect } from "@playwright/test";
import { API_URL, TENANT_ID, UNIT_ID, loginAsOwner, loginAsPlatformAdmin, authHeaders, SKIP_WITHOUT_EXTERNAL_APIS } from "./helpers";

test.describe("Upload", () => {
  test("upload de arquivo retorna URL proxy", async ({ request }) => {
    test.skip(SKIP_WITHOUT_EXTERNAL_APIS.condition, SKIP_WITHOUT_EXTERNAL_APIS.reason);
    const token = await loginAsOwner(request);
    const res = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/files`,
      {
        headers: { Authorization: `Bearer ${token}` },
        multipart: {
          file: { name: "test.txt", mimeType: "application/pdf", buffer: Buffer.from("e2e test") },
          folder: "test",
        },
      }
    );
    expect(res.status()).toBe(201);
    const body = await res.json();
    expect(body.url).toContain(`/api/v1/tenants/${TENANT_ID}/files/`);
    expect(body.filename).toBe("test.txt");

    // Download sem auth (público)
    const downloadRes = await request.get(`${API_URL}${body.url}`);
    expect(downloadRes.status()).toBe(200);
  });
});

test.describe("Dashboard", () => {
  test("owner vê métricas do tenant", async ({ request }) => {
    const token = await loginAsOwner(request);
    const res = await request.get(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/dashboard?month=3&year=2026`,
      { headers: authHeaders(token) }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.overview).toBeTruthy();
    expect(body.overview.activeContracts).toBeGreaterThanOrEqual(0);
    expect(body.quotations).toBeTruthy();
    expect(body.sellers).toBeTruthy();
  });
});

test.describe("Admin Tenants", () => {
  test("platform admin lista tenants", async ({ request }) => {
    const token = await loginAsPlatformAdmin(request);
    const res = await request.get(`${API_URL}/api/v1/admin/tenants`, {
      headers: authHeaders(token),
    });
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.content.length).toBeGreaterThan(0);
  });

  test("platform admin atualiza dados da empresa", async ({ request }) => {
    const token = await loginAsPlatformAdmin(request);
    const res = await request.put(
      `${API_URL}/api/v1/admin/tenants/${TENANT_ID}`,
      {
        headers: authHeaders(token),
        data: {
          cnpj: "12.345.678/0001-90",
          phone: "(91) 98765-4321",
          email: "e2e@test.com",
        },
      }
    );
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.cnpj).toBe("12.345.678/0001-90");
  });
});

test.describe("Public Landing", () => {
  test("buscar unidade por slug retorna branding do tenant", async ({ request }) => {
    const res = await request.get(`${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/slug/matriz`);
    expect(res.status()).toBe(200);
    const body = await res.json();
    // LandingResponse: allowlist campo a campo, com unit/tenant aninhados. Traz tudo que a página
    // precisa numa chamada — e nunca a entidade Tenant, que carrega credenciais cifradas do WhatsApp.
    expect(body.tenant.name).toBeTruthy();
    expect(body.tenant.id).toBe(TENANT_ID);
    expect(body.unit.id).toBe(UNIT_ID);
    expect(body.tenant.whatsappAccessToken).toBeUndefined();
    expect(body.tenant.whatsappAppSecret).toBeUndefined();
  });

  test("unidade inexistente retorna 404", async ({ request }) => {
    const res = await request.get(`${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/slug/nao-existe`);
    expect(res.status()).toBe(404);
  });
});

test.describe("Email", () => {
  // Este teste bate na API real da Resend e ENVIA um e-mail de verdade. Fica
  // desligado por padrão: rodá-lo no CI dispararia um envio a cada PR, e a
  // chave nunca pode viver no repositório. Para exercitá-lo pontualmente,
  // exporte RESEND_API_KEY, RESEND_FROM e RESEND_TO no seu ambiente local.
  const apiKey = process.env.RESEND_API_KEY;
  const from = process.env.RESEND_FROM;
  const to = process.env.RESEND_TO;

  test("Resend API key funciona", async ({ request }) => {
    test.skip(
      !apiKey || !from || !to,
      "Defina RESEND_API_KEY, RESEND_FROM e RESEND_TO para rodar este teste."
    );

    const res = await request.post("https://api.resend.com/emails", {
      headers: {
        Authorization: `Bearer ${apiKey}`,
        "Content-Type": "application/json",
      },
      data: {
        from,
        to,
        subject: "E2E Test",
        html: "<p>E2E test email</p>",
      },
    });
    expect(res.status()).toBe(200);
    const body = await res.json();
    expect(body.id).toBeTruthy();
  });
});
