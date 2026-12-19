/** Rollen, so wie das Backend sie kennt. */
export type Rolle = "HAUSBANK_BERATER" | "FOERDERBANK_SACHBEARBEITER" | "FOERDERBANK_FREIGEBER" | "REVISOR";

export interface Anmeldung {
  benutzername: string;
  rollen: Rolle[];
  /** Ablaufzeit in Millisekunden seit 1970 */
  laeuftAbUm: number;
}

/**
 * Liest Name und Rollen aus dem Access Token, NUR um die Oberfläche passend anzuzeigen (z. B. Knöpfe
 * auszublenden). Die Signatur wird hier nicht geprüft und das ist auch nicht nötig: Sicherheit entsteht
 * allein im Backend, das jeden Aufruf mit dem Token prüft. Ein manipuliertes Token ändert nur die Anzeige.
 */
export function leseToken(accessToken: string): Anmeldung {
  const teile = accessToken.split(".");
  if (teile.length !== 3) throw new Error("Kein gültiges Token");
  const json = decodeURIComponent(
    atob(teile[1].replace(/-/g, "+").replace(/_/g, "/"))
      .split("")
      .map((c) => "%" + c.charCodeAt(0).toString(16).padStart(2, "0"))
      .join(""),
  );
  const nutzdaten = JSON.parse(json) as {
    preferred_username?: string;
    exp?: number;
    realm_access?: { roles?: string[] };
  };
  const bekannte: Rolle[] = ["HAUSBANK_BERATER", "FOERDERBANK_SACHBEARBEITER", "FOERDERBANK_FREIGEBER", "REVISOR"];
  return {
    benutzername: nutzdaten.preferred_username ?? "unbekannt",
    rollen: bekannte.filter((r) => nutzdaten.realm_access?.roles?.includes(r)),
    laeuftAbUm: (nutzdaten.exp ?? 0) * 1000,
  };
}
