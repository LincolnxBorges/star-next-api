import { test, expect } from "@playwright/test";
import { API_URL, TENANT_ID, UNIT_ID, loginAsOwner, authHeaders } from "./helpers";

/**
 * Vertical `Lead` (Fase 1 da landing): o contato que a landing captura quando o veículo não pôde ser
 * cotado, e o atendimento dele no painel.
 *
 * Antes disso, `saveAsLead` não era honrado por ninguém: qualquer falha de lookup virava 400 e o
 * contato ia para o lixo — inclusive o `OVER_LIMIT`, que é lead qualificado.
 *
 * <p>Não depende de credencial de API externa <b>de propósito</b>: a placa usada não resolve, e os dois
 * desfechos possíveis (`NOT_FOUND` com PowerCRM configurado, `API_ERROR` sem ele) têm
 * `saveAsLead = true`. O que se testa é a captura, não o lookup.
 */
test.describe("Leads — captura pela landing e atendimento no painel", () => {
  let ownerToken: string;

  /** Placa sintaticamente válida que não existe — falha o lookup por qualquer caminho. */
  const UNRESOLVABLE_PLATE = "ZZZ9Z99";

  async function captureLead(request: import("@playwright/test").APIRequestContext) {
    const res = await request.post(
      `${API_URL}/api/v1/public/tenants/${TENANT_ID}/units/${UNIT_ID}/quotations`,
      {
        data: {
          customerName: `E2E Lead ${Date.now()}`,
          customerPhone: "91999000222",
          cep: "68501000",
          street: "Rua do Lead",
          number: "10",
          neighborhood: "Centro",
          city: "Parauapebas",
          state: "PA",
          plate: UNRESOLVABLE_PLATE,
          usageType: "PARTICULAR",
          clientCategory: "LEVE",
        },
      }
    );
    return res;
  }

  test.beforeAll(async ({ request }) => {
    ownerToken = await loginAsOwner(request);
  });

  test("lookup falho captura o lead em vez de devolver erro", async ({ request }) => {
    const res = await captureLead(request);

    // 201 mesmo sem cotação: a landing não bloqueia, ela promete contato.
    expect(res.status()).toBe(201);
    const body = await res.json();
    expect(body.outcome).toBe("LEAD");
    expect(body.quotation).toBeNull();
    expect(body.lead.reason).toBeTruthy();
    // O id interno do lead NÃO é devolvido ao visitante anônimo.
    expect(body.lead.id).toBeUndefined();
  });

  test("lead capturado nasce em NOVO e aparece no painel", async ({ request }) => {
    await captureLead(request);

    const list = await request.get(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/leads?status=NOVO`,
      { headers: authHeaders(ownerToken) }
    );
    expect(list.status()).toBe(200);
    const page = await list.json();
    expect(page.content.length).toBeGreaterThan(0);

    const lead = page.content[0];
    expect(lead.status).toBe("NOVO");
    expect(lead.plate).toBe(UNRESOLVABLE_PLATE);
    expect(lead.contact.name).toContain("E2E Lead");
    expect(lead.lookupError).toBeTruthy();
  });

  test("vendedor move o lead por toda a máquina de estados", async ({ request }) => {
    await captureLead(request);
    const lead = await firstNewLead(request);

    const emContato = await updateStatus(request, lead.id, { status: "EM_CONTATO" });
    expect(emContato.status()).toBe(200);
    expect((await emContato.json()).status).toBe("EM_CONTATO");

    const convertido = await updateStatus(request, lead.id, { status: "CONVERTIDO" });
    expect(convertido.status()).toBe(200);
    expect((await convertido.json()).status).toBe("CONVERTIDO");

    // CONVERTIDO é terminal — 400 pelo GlobalExceptionHandler (IllegalArgumentException).
    const depois = await updateStatus(request, lead.id, { status: "EM_CONTATO" });
    expect(depois.status()).toBe(400);
  });

  test("NOVO → CONVERTIDO direto é permitido (fechou no primeiro contato)", async ({ request }) => {
    await captureLead(request);
    const lead = await firstNewLead(request);

    const res = await updateStatus(request, lead.id, { status: "CONVERTIDO" });
    expect(res.status()).toBe(200);
    expect((await res.json()).status).toBe("CONVERTIDO");
  });

  test("DESCARTADO sem motivo é rejeitado; com motivo, grava", async ({ request }) => {
    await captureLead(request);
    const lead = await firstNewLead(request);

    const semMotivo = await updateStatus(request, lead.id, { status: "DESCARTADO" });
    expect(semMotivo.status()).toBe(400);

    const comMotivo = await updateStatus(request, lead.id, {
      status: "DESCARTADO",
      discardReason: "Já tem proteção contratada",
    });
    expect(comMotivo.status()).toBe(200);
    const body = await comMotivo.json();
    expect(body.status).toBe("DESCARTADO");
    expect(body.discardReason).toBe("Já tem proteção contratada");
  });

  test("não existe endpoint de criação de lead no painel", async ({ request }) => {
    // Lead nasce da landing. Um POST aqui abriria um caminho paralelo ao funil, com outras regras.
    const res = await request.post(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/leads`,
      { headers: authHeaders(ownerToken), data: { customerName: "Manual" } }
    );
    expect(res.status()).toBe(405);
  });

  // --- helpers locais ---

  async function firstNewLead(request: import("@playwright/test").APIRequestContext) {
    const res = await request.get(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/leads?status=NOVO`,
      { headers: authHeaders(ownerToken) }
    );
    const page = await res.json();
    expect(page.content.length).toBeGreaterThan(0);
    return page.content[0];
  }

  async function updateStatus(
    request: import("@playwright/test").APIRequestContext,
    leadId: string,
    data: Record<string, unknown>
  ) {
    return request.put(
      `${API_URL}/api/v1/tenants/${TENANT_ID}/units/${UNIT_ID}/leads/${leadId}/status`,
      { headers: authHeaders(ownerToken), data }
    );
  }
});
