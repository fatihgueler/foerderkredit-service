import { describe, expect, it } from "vitest";
import { base64Url, berechneChallenge, zufallsText } from "./pkce";

describe("PKCE", () => {
  it("berechnet die code_challenge exakt wie im Testvektor von RFC 7636 (Anhang B)", async () => {
    const verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    expect(await berechneChallenge(verifier)).toBe("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
  });

  it("kodiert Base64url ohne Padding und ohne + und /", () => {
    expect(base64Url(new Uint8Array([251, 255, 254]))).toBe("-__-");
    expect(base64Url(new Uint8Array([1]))).toBe("AQ");
  });

  it("erzeugt unterschiedliche Zufallstexte in passender Länge", () => {
    const a = zufallsText();
    expect(a).not.toBe(zufallsText());
    expect(a.length).toBeGreaterThanOrEqual(43);
    expect(a).toMatch(/^[A-Za-z0-9_-]+$/);
  });
});
