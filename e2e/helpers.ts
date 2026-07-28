import { APIRequestContext } from "@playwright/test";

/**
 * Nenhuma credencial vive neste arquivo. A suite cria e altera dados (sellers,
 * cotações, contratos) — rodá-la contra produção sujaria o banco. Por isso o
 * default aponta para o ambiente local/efêmero e as credenciais vêm do ambiente.
 */

function requireEnv(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(
      `${name} não definida. A suite E2E precisa de credenciais vindas do ambiente ` +
        `(veja .env.example). Em CI o workflow as injeta; localmente, use o ambiente ` +
        `efêmero do docker-compose.`
    );
  }
  return value;
}

const API_URL = process.env.API_URL ?? "http://localhost:8080";
const TENANT_ID =
  process.env.E2E_TENANT_ID ?? "b0000000-0000-0000-0000-000000000001";
const UNIT_ID = process.env.E2E_UNIT_ID ?? "d0000000-0000-0000-0000-000000000001";

const OWNER_EMAIL = requireEnv("E2E_OWNER_EMAIL");
const OWNER_PASSWORD = requireEnv("E2E_OWNER_PASSWORD");

export { API_URL, TENANT_ID, UNIT_ID, OWNER_EMAIL };

export async function loginAsOwner(request: APIRequestContext): Promise<string> {
  const res = await request.post(`${API_URL}/api/v1/auth/login`, {
    data: {
      email: OWNER_EMAIL,
      password: OWNER_PASSWORD,
      tenantId: TENANT_ID,
    },
  });
  const data = await res.json();
  return data.accessToken;
}

export async function loginAsPlatformAdmin(request: APIRequestContext): Promise<string> {
  const res = await request.post(`${API_URL}/api/v1/auth/login`, {
    data: {
      email: OWNER_EMAIL,
      password: OWNER_PASSWORD,
    },
  });
  const data = await res.json();
  return data.accessToken;
}

export async function loginAsSeller(
  request: APIRequestContext,
  email: string,
  password: string
): Promise<string> {
  const res = await request.post(`${API_URL}/api/v1/auth/login`, {
    data: { email, password, tenantId: TENANT_ID },
  });
  const data = await res.json();
  return data.accessToken;
}

export function authHeaders(token: string) {
  return {
    Authorization: `Bearer ${token}`,
    "Content-Type": "application/json",
    Accept: "application/json",
  };
}
