/**
 * PKCE (Proof Key for Code Exchange) für den Authorization-Code-Flow.
 *
 * Idee: Das Frontend ist ein "öffentlicher Client" und kann kein Geheimnis verstecken. Statt eines Geheimnisses
 * erzeugt es pro Anmeldung ein Zufallswort (code_verifier) und schickt nur dessen Hash (code_challenge) zu
 * Keycloak. Beim Eintauschen des Codes gegen das Token muss es das Zufallswort selbst vorzeigen. Wer den Code
 * unterwegs abfängt, kennt das Zufallswort nicht und kann ihn nicht einlösen.
 */

/** Base64 in der URL-sicheren Variante ohne "=" (Base64url, RFC 4648). */
export function base64Url(bytes: Uint8Array): string {
  let text = "";
  for (const b of bytes) text += String.fromCharCode(b);
  return btoa(text).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Zufälliger Text aus kryptografisch sicheren Zufallsbytes (nicht Math.random!). */
export function zufallsText(anzahlBytes = 48): string {
  const bytes = new Uint8Array(anzahlBytes);
  crypto.getRandomValues(bytes);
  return base64Url(bytes);
}

/** code_challenge = BASE64URL(SHA-256(code_verifier)), Methode "S256". */
export async function berechneChallenge(verifier: string): Promise<string> {
  const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier));
  return base64Url(new Uint8Array(hash));
}
