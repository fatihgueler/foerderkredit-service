import { defineConfig } from "@playwright/test";

// Voraussetzung: Backend (8080), Keycloak (8180, Demo-Realm) und Postgres laufen. Siehe README, Abschnitt Frontend.
export default defineConfig({
  testDir: "./e2e",
  timeout: 90_000,
  workers: 1,
  reporter: "list",
  use: {
    baseURL: process.env.BASE_URL ?? "http://localhost:5173",
    trace: "off",
    // Optional: eigener Chromium-Pfad, falls die Playwright-Browser nicht installiert sind (z. B. in Containern).
    launchOptions: process.env.CHROMIUM_PFAD ? { executablePath: process.env.CHROMIUM_PFAD } : {},
  },
  // Gegen eine bereits laufende Demo (BASE_URL gesetzt) wird kein eigener Dev-Server gestartet.
  webServer: process.env.BASE_URL ? undefined : { command: "npm run dev", url: "http://localhost:5173", reuseExistingServer: true },
});
