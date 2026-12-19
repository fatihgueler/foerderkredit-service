import type { Rolle } from "./token";
import type { AntragStatus } from "./typen";

/**
 * Welche Zielstatus eine Rolle setzen darf. Das ist eine KOPIE der Regeln aus dem Backend
 * (StatuswechselBerechtigung und AntragStatus) und dient nur dazu, passende Knöpfe anzuzeigen.
 * Entscheidend bleibt das Backend: Es lehnt unzulässige Aufrufe mit 403 bzw. 409 ab.
 */
const ZIELSTATUS_JE_ROLLE: Record<AntragStatus, Rolle[]> = {
  EINGEREICHT: [],
  IN_PRUEFUNG: ["FOERDERBANK_SACHBEARBEITER"],
  RUECKFRAGE: ["FOERDERBANK_SACHBEARBEITER"],
  WARTET_AUF_FREIGABE: ["FOERDERBANK_SACHBEARBEITER"],
  ABGELEHNT: ["FOERDERBANK_SACHBEARBEITER", "FOERDERBANK_FREIGEBER"],
  BEWILLIGT: ["FOERDERBANK_FREIGEBER"],
  ZURUECKGEZOGEN: ["HAUSBANK_BERATER", "FOERDERBANK_SACHBEARBEITER"],
  AUSGEZAHLT: [],
};

const FOLGESTATUS: Record<AntragStatus, AntragStatus[]> = {
  EINGEREICHT: ["IN_PRUEFUNG", "ZURUECKGEZOGEN"],
  IN_PRUEFUNG: ["RUECKFRAGE", "WARTET_AUF_FREIGABE", "ABGELEHNT", "ZURUECKGEZOGEN"],
  RUECKFRAGE: ["IN_PRUEFUNG", "ZURUECKGEZOGEN"],
  WARTET_AUF_FREIGABE: ["BEWILLIGT", "ABGELEHNT", "ZURUECKGEZOGEN"],
  BEWILLIGT: ["AUSGEZAHLT"],
  ABGELEHNT: [],
  ZURUECKGEZOGEN: [],
  AUSGEZAHLT: [],
};

export function moeglicheAktionen(status: AntragStatus, rollen: Rolle[]): AntragStatus[] {
  return FOLGESTATUS[status].filter((ziel) => ZIELSTATUS_JE_ROLLE[ziel].some((r) => rollen.includes(r)));
}

export function hatRolle(rollen: Rolle[], ...gesucht: Rolle[]): boolean {
  return gesucht.some((r) => rollen.includes(r));
}

export const STATUS_TEXT: Record<AntragStatus, string> = {
  EINGEREICHT: "Eingereicht",
  IN_PRUEFUNG: "In Prüfung",
  RUECKFRAGE: "Rückfrage",
  WARTET_AUF_FREIGABE: "Wartet auf Freigabe",
  BEWILLIGT: "Bewilligt",
  ABGELEHNT: "Abgelehnt",
  ZURUECKGEZOGEN: "Zurückgezogen",
  AUSGEZAHLT: "Ausgezahlt",
};

export const AKTION_TEXT: Partial<Record<AntragStatus, string>> = {
  IN_PRUEFUNG: "In Prüfung nehmen",
  RUECKFRAGE: "Rückfrage stellen",
  WARTET_AUF_FREIGABE: "Zur Freigabe geben",
  BEWILLIGT: "Bewilligen",
  ABGELEHNT: "Ablehnen",
  ZURUECKGEZOGEN: "Zurückziehen",
};
