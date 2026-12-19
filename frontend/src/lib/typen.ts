/** Typen passend zu den Antworten des Backends (siehe die Records im Java-Paket). */
export type AntragStatus =
  | "EINGEREICHT" | "IN_PRUEFUNG" | "RUECKFRAGE" | "WARTET_AUF_FREIGABE"
  | "BEWILLIGT" | "ABGELEHNT" | "ZURUECKGEZOGEN" | "AUSGEZAHLT";

export const ALLE_STATUS: AntragStatus[] = [
  "EINGEREICHT", "IN_PRUEFUNG", "RUECKFRAGE", "WARTET_AUF_FREIGABE",
  "BEWILLIGT", "ABGELEHNT", "ZURUECKGEZOGEN", "AUSGEZAHLT",
];

export interface Antrag {
  id: string;
  hausbankId: string;
  antragstellerName: string;
  rechtsform: string;
  branche: string;
  bundesland: string;
  mitarbeiterAnzahl: number;
  jahresumsatz: number;
  kreditbetrag: number;
  laufzeitJahre: number;
  tilgungsfreieJahre: number;
  foerderprogramm: string | null;
  sollzinsProzent: number;
  verwendungszweck: string;
  ibanMaske: string | null;
  status: AntragStatus;
  erstelltAm: string;
  geaendertAm: string;
  version: number;
}

export interface Seite<T> {
  inhalt: T[];
  seite: number;
  groesse: number;
  gesamtAnzahl: number;
  gesamtSeiten: number;
}

export interface Foerderprogramm {
  code: string;
  name: string;
  zinssatzProzent: number;
  hoechstbetrag: number;
  minLaufzeitJahre: number;
  maxLaufzeitJahre: number;
}

export interface Rate {
  monat: number;
  datum: string;
  zinsanteil: number;
  tilgungsanteil: number;
  rate: number;
  restschuld: number;
}

export interface Tilgungsplan {
  raten: Rate[];
  gesamtZinsen: number;
  gesamtTilgung: number;
}

export interface RegelErgebnis {
  regelName: string;
  erfuellt: boolean;
  begruendung: string;
}

export interface Pruefungsergebnis {
  antragId: string;
  foerderfaehig: boolean;
  regelergebnisse: RegelErgebnis[];
}

export interface AuditEintrag {
  id: string;
  lfdNr: number;
  vonStatus: AntragStatus | null;
  nachStatus: AntragStatus;
  kommentar: string | null;
  bearbeiter: string;
  zeitpunkt: string;
  vorKette: boolean;
}

export interface KettenPruefung {
  gueltig: boolean;
  eintraegeGesamt: number;
  davonVorKette: number;
  geprueft: number;
  ersteAbweichung: number | null;
  grund: string | null;
}

export interface Auszahlung {
  id: string;
  antragId: string;
  betrag: number;
  status: "ANGEFORDERT" | "AUSGEZAHLT" | "FEHLGESCHLAGEN";
  ibanMaske: string;
  angefordertVon: string;
  angefordertAm: string;
  abgeschlossenAm: string | null;
  zahlungsreferenz: string | null;
  versuche: number;
}
