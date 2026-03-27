import { APIRequestContext } from "@playwright/test";

const API_URL = process.env.API_URL ?? "https://api.starprotecaoai.com.br";
const TENANT_ID = "b0000000-0000-0000-0000-000000000001";
const UNIT_ID = "d0000000-0000-0000-0000-000000000001";

export { API_URL, TENANT_ID, UNIT_ID };

export async function loginAsOwner(request: APIRequestContext): Promise<string> {
  const res = await request.post(`${API_URL}/api/v1/auth/login`, {
    data: {
      email: "owner@starprotecao.com.br",
      password: "Star@2026",
      tenantId: TENANT_ID,
    },
  });
  const data = await res.json();
  return data.accessToken;
}

export async function loginAsPlatformAdmin(request: APIRequestContext): Promise<string> {
  const res = await request.post(`${API_URL}/api/v1/auth/login`, {
    data: {
      email: "owner@starprotecao.com.br",
      password: "Star@2026",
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
