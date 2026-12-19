// Erzeugt die Screenshots für die README (docs/screenshots). Voraussetzung: Backend, Keycloak, Postgres und
// `npm run dev` laufen wie beim Playwright-Test. Legt Demo-Daten über die API an (alles erfunden, nur lokal).
import { chromium } from "@playwright/test";

const API = "http://localhost:8080", KC = "http://localhost:8180/realms/foerderkredit/protocol/openid-connect/token";
const AUS = new URL("../../docs/screenshots/", import.meta.url).pathname;

async function token(benutzer) {
  const r = await fetch(KC, { method: "POST", body: new URLSearchParams({ grant_type: "password", client_id: "foerderkredit-demo-cli", username: benutzer, password: "demo-passwort" }) });
  return (await r.json()).access_token;
}
async function api(benutzer, pfad, optionen = {}) {
  const r = await fetch(API + pfad, { ...optionen, headers: { Authorization: `Bearer ${await token(benutzer)}`, "Content-Type": "application/json", ...optionen.headers } });
  if (!r.ok) throw new Error(`${pfad}: ${r.status} ${await r.text()}`);
  return r.status === 204 ? null : r.json();
}
async function neuerAntrag(name, bisStatus) {
  const a = await api("berater-nord", "/api/antraege", { method: "POST", headers: { "Idempotency-Key": crypto.randomUUID() }, body: JSON.stringify({
    antragstellerName: name, foerderprogramm: "DIGITALISIERUNG", rechtsform: "GMBH", branche: "HANDWERK", bundesland: "NIEDERSACHSEN",
    mitarbeiterAnzahl: 12, jahresumsatz: 1200000, kreditbetrag: 150000, laufzeitJahre: 6, tilgungsfreieJahre: 1,
    verwendungszweck: "Anschaffung einer Maschine", iban: "DE89370400440532013000" }) });
  let version = a.version;
  for (const [ziel, benutzer] of bisStatus) {
    const g = await api(benutzer, `/api/antraege/${a.id}/statuswechsel`, { method: "POST", headers: { "If-Match": `"${version}"` }, body: JSON.stringify({ neuerStatus: ziel, kommentar: "Demo" }) });
    version = g.version;
  }
  return a.id;
}

const wartend = await neuerAntrag("Nordlicht Metallbau GmbH", [["IN_PRUEFUNG", "sachbearbeiter"], ["WARTET_AUF_FREIGABE", "sachbearbeiter"]]);
await neuerAntrag("Küstenwerk Elektro GmbH", [["IN_PRUEFUNG", "sachbearbeiter"]]);
await neuerAntrag("Heidekorn Handel GmbH", []);

const browser = await chromium.launch(process.env.CHROMIUM_PFAD ? { executablePath: process.env.CHROMIUM_PFAD } : {});
async function sitzung(benutzer) {
  const kontext = await browser.newContext({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 1 });
  const seite = await kontext.newPage();
  await seite.goto("http://localhost:5173/");
  await seite.fill("#username", benutzer); await seite.fill("#password", "demo-passwort"); await seite.click("#kc-login");
  await seite.getByTestId("benutzer").waitFor();
  return seite;
}

let s = await sitzung("freigeber");
await s.goto(`http://localhost:5173/antraege/${wartend}`);
await s.getByTestId("status").waitFor();
await s.getByRole("button", { name: "Förderregeln prüfen" }).click();
await s.getByTestId("pruefung").waitFor();
await s.screenshot({ path: AUS + "antrag-detail.png", fullPage: true });
await s.goto(`http://localhost:5173/antraege/${wartend}/tilgungsplan`);
await s.getByTestId("gesamtzinsen").waitFor();
await s.screenshot({ path: AUS + "tilgungsplan.png", fullPage: true });
await s.goto("http://localhost:5173/freigabe");
await s.getByRole("button", { name: "Bewilligen" }).first().waitFor();
await s.screenshot({ path: AUS + "freigabe.png", fullPage: true });

s = await sitzung("revisor");
await s.screenshot({ path: AUS + "uebersicht.png", fullPage: true });
await s.goto(`http://localhost:5173/audit?antrag=${wartend}`);
await s.getByRole("button", { name: "Kette prüfen" }).click();
await s.getByTestId("kettenpruefung").waitFor();
await s.screenshot({ path: AUS + "audit.png", fullPage: true });
await browser.close();
