import { describe, expect, it } from "vitest";
import { hatRolle, moeglicheAktionen } from "./rechte";

describe("moeglicheAktionen", () => {
  it("Sachbearbeiter darf eingereichte Anträge in Prüfung nehmen oder zurückziehen", () => {
    expect(moeglicheAktionen("EINGEREICHT", ["FOERDERBANK_SACHBEARBEITER"])).toEqual(["IN_PRUEFUNG", "ZURUECKGEZOGEN"]);
  });

  it("Berater darf nur zurückziehen", () => {
    expect(moeglicheAktionen("EINGEREICHT", ["HAUSBANK_BERATER"])).toEqual(["ZURUECKGEZOGEN"]);
  });

  it("nur der Freigeber darf bewilligen", () => {
    expect(moeglicheAktionen("WARTET_AUF_FREIGABE", ["FOERDERBANK_SACHBEARBEITER"])).not.toContain("BEWILLIGT");
    expect(moeglicheAktionen("WARTET_AUF_FREIGABE", ["FOERDERBANK_FREIGEBER"])).toContain("BEWILLIGT");
  });

  it("Revisor darf nichts ändern", () => {
    expect(moeglicheAktionen("IN_PRUEFUNG", ["REVISOR"])).toEqual([]);
  });

  it("Endstatus haben keine Aktionen", () => {
    const alle = ["HAUSBANK_BERATER", "FOERDERBANK_SACHBEARBEITER", "FOERDERBANK_FREIGEBER", "REVISOR"] as const;
    expect(moeglicheAktionen("ABGELEHNT", [...alle])).toEqual([]);
    expect(moeglicheAktionen("AUSGEZAHLT", [...alle])).toEqual([]);
  });
});

describe("hatRolle", () => {
  it("prüft, ob eine der gesuchten Rollen vorhanden ist", () => {
    expect(hatRolle(["REVISOR"], "REVISOR", "HAUSBANK_BERATER")).toBe(true);
    expect(hatRolle([], "REVISOR")).toBe(false);
  });
});
