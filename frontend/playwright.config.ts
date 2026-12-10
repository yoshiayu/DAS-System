import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./tests",
  testMatch: "**/*.e2e.ts",
  timeout: 100_000,
  use: {
    baseURL: process.env.DAS_TEST_FRONTEND ?? "http://127.0.0.1:3000",
    browserName: "chromium",
    launchOptions: { executablePath: process.env.DAS_CHROMIUM_PATH },
  },
});
