import { config } from "./config";
import { berechneChallenge, zufallsText } from "./pkce";
import { leseToken, type Anmeldung } from "./token";

const SCHLUESSEL_VERIFIER = "pkce_verifier";
const SCHLUESSEL_STATE = "pkce_state";
const SCHLUESSEL_ZIEL = "anmeldung_ziel";

const basis = `${config.keycloakUrl}/realms/${config.realm}/protocol/openid-connect`;
const redirectUri = () => `${window.location.origin}/`;

// Das Token liegt NUR im Arbeitsspeicher (nicht in localStorage): Ein Skript auf der Seite könnte localStorage
// auslesen, den Speicher einer Variable in einem Modul aber nicht so einfach. Nach dem Neuladen der Seite meldet
// Keycloak (laufende Sitzung dort) den Benutzer sofort wieder an, ohne erneute Passworteingabe.
let accessToken: string | null = null;
let idToken: string | null = null;
let anmeldung: Anmeldung | null = null;

export function aktuellesToken(): string | null {
  return accessToken;
}

export function aktuelleAnmeldung(): Anmeldung | null {
  return anmeldung;
}

/** Leitet zu Keycloak weiter (Authorization Code Flow mit PKCE, Methode S256). */
export async function anmelden(): Promise<void> {
  const verifier = zufallsText(48);
  const state = zufallsText(16);
  sessionStorage.setItem(SCHLUESSEL_VERIFIER, verifier);
  sessionStorage.setItem(SCHLUESSEL_STATE, state);
  // Wohin der Benutzer eigentlich wollte (z. B. ein Lesezeichen auf einen Antrag), damit er nach dem Login dort landet.
  sessionStorage.setItem(SCHLUESSEL_ZIEL, window.location.pathname + window.location.search);
  const parameter = new URLSearchParams({
    client_id: config.clientId,
    response_type: "code",
    scope: "openid",
    redirect_uri: redirectUri(),
    state,
    code_challenge: await berechneChallenge(verifier),
    code_challenge_method: "S256",
  });
  window.location.assign(`${basis}/auth?${parameter}`);
}

/**
 * Wird beim Start der Seite aufgerufen. Kommt der Browser von Keycloak zurück (?code=...&state=...),
 * wird der Code gegen ein Token getauscht. Sonst: noch nicht angemeldet, also zu Keycloak weiterleiten.
 * @returns true, wenn der Benutzer jetzt angemeldet ist
 */
export async function initialisiereAnmeldung(): Promise<boolean> {
  const url = new URL(window.location.href);
  const code = url.searchParams.get("code");
  const state = url.searchParams.get("state");
  if (!code || !state) {
    await anmelden();
    return false;
  }
  const erwarteterState = sessionStorage.getItem(SCHLUESSEL_STATE);
  const verifier = sessionStorage.getItem(SCHLUESSEL_VERIFIER);
  sessionStorage.removeItem(SCHLUESSEL_STATE);
  sessionStorage.removeItem(SCHLUESSEL_VERIFIER);
  // state schützt vor untergeschobenen Antworten (CSRF beim Login): Er muss der sein, den wir selbst gesendet haben.
  if (!verifier || !erwarteterState || state !== erwarteterState) {
    throw new Error("Ungültige Anmeldeantwort (state passt nicht). Bitte neu anmelden.");
  }
  const antwort = await fetch(`${basis}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code",
      client_id: config.clientId,
      code,
      redirect_uri: redirectUri(),
      code_verifier: verifier,
    }),
  });
  if (!antwort.ok) throw new Error("Die Anmeldung wurde von Keycloak abgelehnt.");
  const token = (await antwort.json()) as { access_token: string; id_token?: string };
  accessToken = token.access_token;
  idToken = token.id_token ?? null;
  anmeldung = leseToken(accessToken);
  // Code und state aus der Adresszeile entfernen (der Code ist ohnehin nur einmal gültig).
  window.history.replaceState({}, "", leseZiel() ?? url.pathname);
  return true;
}

/** Nur Pfade innerhalb dieser Anwendung ("/..." aber nicht "//..."), sonst wäre es eine offene Weiterleitung. */
function leseZiel(): string | null {
  const ziel = sessionStorage.getItem(SCHLUESSEL_ZIEL);
  sessionStorage.removeItem(SCHLUESSEL_ZIEL);
  return ziel && ziel.startsWith("/") && !ziel.startsWith("//") ? ziel : null;
}

export function abmelden(): void {
  const parameter = new URLSearchParams({
    client_id: config.clientId,
    post_logout_redirect_uri: redirectUri(),
  });
  if (idToken) parameter.set("id_token_hint", idToken);
  accessToken = null;
  idToken = null;
  anmeldung = null;
  window.location.assign(`${basis}/logout?${parameter}`);
}
