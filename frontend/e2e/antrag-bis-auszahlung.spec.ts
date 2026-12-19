import { expect, test, type Page } from "@playwright/test";

// Demo-Zugangsdaten aus keycloak/foerderkredit-realm.json (nur lokal, alles erfunden).
// Gegen eine Demo im Netz: E2E_PASSWORT setzen (dort ist das Passwort zufällig, nicht "demo-passwort").
const PASSWORT = process.env.E2E_PASSWORT ?? "demo-passwort";
const IBAN = "DE89 3704 0044 0532 0130 00"; // öffentliches Beispiel aus der IBAN-Dokumentation

async function anmelden(page: Page, benutzer: string) {
  await page.goto("/");
  await page.fill("#username", benutzer);
  await page.fill("#password", PASSWORT);
  await page.click("#kc-login");
  await expect(page.getByTestId("benutzer")).toContainText(benutzer);
}

async function abmelden(page: Page) {
  await page.getByRole("button", { name: "Abmelden" }).click();
  await expect(page.locator("#username")).toBeVisible();
}

test("Antrag von der Hausbank bis zur Auszahlung durch die Förderbank", async ({ page }) => {
  // 1. Berater der Hausbank legt den Antrag an
  await anmelden(page, "berater-nord");
  await page.getByRole("link", { name: "Neuer Antrag" }).click();
  const firma = `E2E Beispiel GmbH ${Date.now()}`;
  await page.fill("#antragstellerName", firma);
  await page.selectOption("#foerderprogramm", { index: 0 });
  await page.selectOption("#bundesland", "NIEDERSACHSEN"); // Förderregel "Standort": nur Niedersachsen
  await page.fill("#laufzeitJahre", "5");
  await page.fill("#iban", IBAN);
  await page.getByRole("button", { name: "Antrag anlegen" }).click();
  await expect(page.getByRole("heading", { name: firma })).toBeVisible();
  await expect(page.getByTestId("status")).toHaveText("Eingereicht");
  // Die IBAN wird nie im Klartext angezeigt
  await expect(page.getByTestId("iban")).toContainText("****");
  await expect(page.getByTestId("iban")).not.toContainText("0532");
  const url = page.url();
  await abmelden(page);

  // 2. Sachbearbeiter prüft und gibt zur Freigabe
  await anmelden(page, "sachbearbeiter");
  await page.goto(url);
  await page.getByRole("button", { name: "In Prüfung nehmen" }).click();
  await expect(page.getByTestId("status")).toHaveText("In Prüfung");
  await page.getByRole("button", { name: "Zur Freigabe geben" }).click();
  await expect(page.getByTestId("status")).toHaveText("Wartet auf Freigabe");
  await abmelden(page);

  // 3. Freigeber bewilligt und fordert die Auszahlung an
  await anmelden(page, "freigeber");
  await page.goto(url);
  await page.getByRole("button", { name: "Bewilligen" }).click();
  await expect(page.getByTestId("status")).toHaveText("Bewilligt");
  await page.getByRole("button", { name: "Auszahlung anfordern" }).click();

  // 4. Der Hintergrund-Worker zahlt aus (läuft alle paar Sekunden); die Seite fragt selbst nach
  await expect(page.getByTestId("status")).toHaveText("Ausgezahlt", { timeout: 30_000 });
  await expect(page.getByTestId("auszahlung-status")).toHaveText("AUSGEZAHLT");
  await expect(page.getByTestId("zahlungsreferenz")).not.toBeEmpty();
});
