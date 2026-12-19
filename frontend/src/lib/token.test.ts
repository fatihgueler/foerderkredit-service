import { describe, expect, it } from "vitest";
import { leseToken } from "./token";

function token(nutzdaten: object): string {
  const utf8 = (o: object) => String.fromCharCode(...new TextEncoder().encode(JSON.stringify(o)));
  const teil = (o: object) => btoa(utf8(o)).replace(/=+$/, "").replace(/\+/g, "-").replace(/\//g, "_");
  return `${teil({ alg: "none" })}.${teil(nutzdaten)}.sig`;
}

describe("leseToken", () => {
  it("liest Name, bekannte Rollen und Ablaufzeit", () => {
    const a = leseToken(token({ preferred_username: "freigeber", exp: 100, realm_access: { roles: ["FOERDERBANK_FREIGEBER", "offline_access"] } }));
    expect(a.benutzername).toBe("freigeber");
    expect(a.rollen).toEqual(["FOERDERBANK_FREIGEBER"]);
    expect(a.laeuftAbUm).toBe(100_000);
  });

  it("kommt mit Umlauten im Namen zurecht", () => {
    expect(leseToken(token({ preferred_username: "jörg" })).benutzername).toBe("jörg");
  });

  it("liefert ohne Rollen eine leere Liste", () => {
    expect(leseToken(token({ preferred_username: "x" })).rollen).toEqual([]);
  });

  it("lehnt Text ohne drei Teile ab", () => {
    expect(() => leseToken("kein-token")).toThrow();
  });
});
