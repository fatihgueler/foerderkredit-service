import { anmelden, aktuellesToken } from "./auth";
import { config } from "./config";
import type {
  Antrag, AntragStatus, AuditEintrag, Auszahlung, Foerderprogramm, KettenPruefung, Pruefungsergebnis, Seite, Tilgungsplan,
} from "./typen";

/** Fehler des Backends (Format RFC 9457 "problem+json") oder des Netzwerks, für die Anzeige aufbereitet. */
export class ApiFehler extends Error {
  constructor(
    public readonly status: number,
    public readonly titel: string,
    message: string,
    /** Meldungen je Eingabefeld (bei 400) */
    public readonly felder: Record<string, string> = {},
    /** Verstöße gegen Programmgrenzen (bei 422) */
    public readonly verstoesse: string[] = [],
  ) {
    super(message);
  }
}

interface Anfrage {
  methode?: "GET" | "POST";
  body?: unknown;
  header?: Record<string, string>;
}

async function rufe(pfad: string, anfrage: Anfrage = {}): Promise<Response> {
  const token = aktuellesToken();
  let antwort: Response;
  try {
    antwort = await fetch(`${config.apiUrl}${pfad}`, {
      method: anfrage.methode ?? "GET",
      headers: {
        Accept: "application/json",
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(anfrage.body !== undefined ? { "Content-Type": "application/json" } : {}),
        ...anfrage.header,
      },
      body: anfrage.body !== undefined ? JSON.stringify(anfrage.body) : undefined,
    });
  } catch {
    throw new ApiFehler(0, "Keine Verbindung", "Die API ist nicht erreichbar. Läuft das Backend auf " + config.apiUrl + "?");
  }
  if (antwort.status === 401) {
    // Token abgelaufen oder ungültig: neu anmelden (Keycloak hat meist noch eine Sitzung, dann geht es ohne Passwort).
    await anmelden();
  }
  if (!antwort.ok) throw await alsFehler(antwort);
  return antwort;
}

async function alsFehler(antwort: Response): Promise<ApiFehler> {
  let problem: { title?: string; detail?: string; fehler?: Record<string, string>; verstoesse?: string[] } = {};
  try {
    problem = await antwort.json();
  } catch {
    /* keine JSON-Antwort */
  }
  let detail = problem.detail ?? `Fehler ${antwort.status}`;
  if (antwort.status === 429) {
    const warten = antwort.headers.get("Retry-After");
    detail = `Zu viele Anfragen.${warten ? ` Bitte in ${warten} Sekunden erneut versuchen.` : ""}`;
  }
  return new ApiFehler(antwort.status, problem.title ?? "Fehler", detail, problem.fehler ?? {}, problem.verstoesse ?? []);
}

/** Das ETag ist die Version in Anführungszeichen, z. B. "3". Für If-Match wird es unverändert zurückgeschickt. */
export function etagFuer(version: number): string {
  return `"${version}"`;
}

export const api = {
  async foerderprogramme(): Promise<Foerderprogramm[]> {
    return (await rufe("/api/foerderprogramme")).json();
  },

  async antraege(status: AntragStatus | "", seite = 0, groesse = 10): Promise<Seite<Antrag>> {
    const parameter = new URLSearchParams({ page: String(seite), size: String(groesse) });
    if (status) parameter.set("status", status);
    return (await rufe(`/api/antraege?${parameter}`)).json();
  },

  async antrag(id: string): Promise<Antrag> {
    return (await rufe(`/api/antraege/${id}`)).json();
  },

  /** Idempotency-Key: Bei einer Wiederholung derselben Eingabe (z. B. Doppelklick) mit demselben Wert entsteht kein zweiter Antrag. */
  async legeAn(daten: Record<string, unknown>, idempotencyKey: string): Promise<Antrag> {
    return (await rufe("/api/antraege", { methode: "POST", body: daten, header: { "Idempotency-Key": idempotencyKey } })).json();
  },

  async pruefung(id: string): Promise<Pruefungsergebnis> {
    return (await rufe(`/api/antraege/${id}/pruefung`, { methode: "POST" })).json();
  },

  async tilgungsplan(id: string): Promise<Tilgungsplan> {
    return (await rufe(`/api/antraege/${id}/tilgungsplan`)).json();
  },

  /** @param version die zuletzt gelesene Version des Antrags (wird als If-Match geschickt) */
  async statuswechsel(id: string, version: number, neuerStatus: AntragStatus, kommentar: string): Promise<Antrag> {
    return (await rufe(`/api/antraege/${id}/statuswechsel`, {
      methode: "POST",
      body: { neuerStatus, kommentar: kommentar || undefined },
      header: { "If-Match": etagFuer(version) },
    })).json();
  },

  async historie(id: string): Promise<AuditEintrag[]> {
    return (await rufe(`/api/antraege/${id}/historie`)).json();
  },

  async kettenpruefung(id: string): Promise<KettenPruefung> {
    return (await rufe(`/api/antraege/${id}/audit/pruefung`)).json();
  },

  /** @returns null, wenn es noch keine Auszahlung gibt (404) */
  async auszahlung(id: string): Promise<Auszahlung | null> {
    try {
      return await (await rufe(`/api/antraege/${id}/auszahlung`)).json();
    } catch (e) {
      if (e instanceof ApiFehler && e.status === 404) return null;
      throw e;
    }
  },

  async fordereAuszahlungAn(id: string, idempotencyKey: string): Promise<Auszahlung> {
    return (await rufe(`/api/antraege/${id}/auszahlung`, { methode: "POST", header: { "Idempotency-Key": idempotencyKey } })).json();
  },
};
