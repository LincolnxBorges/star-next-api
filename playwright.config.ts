import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./e2e",
  timeout: 30000,
  retries: 0,
  use: {
    // Default LOCAL de propósito: a suite cria sellers, cotações e contratos.
    // Apontá-la para produção escreveria dados reais. O ambiente efêmero do CI
    // (e o docker-compose local) sobem em localhost:8080.
    baseURL: process.env.API_URL ?? "http://localhost:8080",
  },
});
