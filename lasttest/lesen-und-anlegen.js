// Lasttest mit k6 (https://k6.io): Berater der Hausbank liest Programme und Antragsliste, legt gelegentlich einen Antrag an.
// Nur gegen eine LOKALE Demo-Umgebung verwenden (Demo-Benutzer, erfundene Daten). Aufruf siehe README, Abschnitt Lasttest.
import http from "k6/http";
import { check } from "k6";

// Einfache UUID v4 (kein Netzwerkzugriff auf externe k6-Bibliotheken nötig).
function uuidv4() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const z = (Math.random() * 16) | 0;
    return (c === "x" ? z : (z & 0x3) | 0x8).toString(16);
  });
}

const API = __ENV.API_URL || "http://localhost:8080";
const KEYCLOAK = __ENV.KEYCLOAK_URL || "http://localhost:8180";
const VUS = Number(__ENV.VUS || 20);
const DAUER = __ENV.DAUER || "40s";

export const options = {
  scenarios: {
    berater: { executor: "constant-vus", vus: VUS, duration: DAUER },
  },
  // Bewusst nur Anzeige, kein Abbruch: Die Zahlen sollen gemessen, nicht vorab festgelegt werden.
  summaryTrendStats: ["avg", "med", "p(95)", "p(99)", "max"],
};

export function setup() {
  // Demo-Token (5 Minuten gültig) über den Passwort-Flow des Demo-Clients; reicht für die Dauer des Tests.
  const antwort = http.post(`${KEYCLOAK}/realms/foerderkredit/protocol/openid-connect/token`, {
    grant_type: "password", client_id: "foerderkredit-demo-cli", username: "berater-nord", password: "demo-passwort",
  });
  return { token: antwort.json("access_token") };
}

export default function (daten) {
  const kopf = { Authorization: `Bearer ${daten.token}`, Accept: "application/json" };

  let r = http.get(`${API}/api/foerderprogramme`, { headers: kopf, tags: { name: "GET programme" } });
  check(r, { "programme 200": (x) => x.status === 200 });

  r = http.get(`${API}/api/antraege?page=0&size=20`, { headers: kopf, tags: { name: "GET antraege" } });
  check(r, { "liste 200": (x) => x.status === 200 });

  // Etwa jede zehnte Runde legt einen Antrag an (mit Idempotency-Key, wie die Oberfläche).
  if (Math.random() < 0.1) {
    const body = JSON.stringify({
      antragstellerName: `Lasttest Beispiel GmbH ${uuidv4().slice(0, 8)}`,
      foerderprogramm: "DIGITALISIERUNG", rechtsform: "GMBH", branche: "HANDWERK", bundesland: "NIEDERSACHSEN",
      mitarbeiterAnzahl: 10, jahresumsatz: 1000000, kreditbetrag: 100000, laufzeitJahre: 5, tilgungsfreieJahre: 1,
      verwendungszweck: "Lasttest", iban: "DE89370400440532013000",
    });
    r = http.post(`${API}/api/antraege`, body, {
      headers: { ...kopf, "Content-Type": "application/json", "Idempotency-Key": uuidv4() },
      tags: { name: "POST antrag" },
    });
    check(r, { "anlegen 201": (x) => x.status === 201 });
  }
}
