# Keycloak-Realm "foerderkredit" (nur DEMO)

`foerderkredit-realm.json` wird von `docker compose up -d` beim ersten Start importiert.
**Alle Benutzer, Passwörter und Banken sind erfunden und nur für die lokale Entwicklung.**

| Benutzer (Passwort für alle: `demo-passwort`) | Rolle(n) | Hausbank |
|-----------------------------------------------|----------|----------|
| `berater-nord` | HAUSBANK_BERATER | `hausbank-nord` |
| `berater-sued` | HAUSBANK_BERATER | `hausbank-sued` |
| `sachbearbeiter` | FOERDERBANK_SACHBEARBEITER | – |
| `freigeber` | FOERDERBANK_FREIGEBER | – |
| `sachbearbeiter-freigeber` | beide Förderbank-Rollen (für den Test des Vier-Augen-Prinzips) | – |
| `revisor` | REVISOR | – |

Clients:

- `foerderkredit-frontend`: öffentlicher Client, Authorization Code Flow mit PKCE (S256). Für das spätere Frontend.
- `foerderkredit-demo-cli`: **nur Demo**, erlaubt den Passwort-Flow, damit man mit `curl` und in Tests
  ohne Browser ein Token holen kann. In einer echten Umgebung gäbe es diesen Client nicht.

Der Access Token enthält: `iss` (Aussteller), `aud` = `foerderkredit-api`, `preferred_username`,
`realm_access.roles` (Rollen) und `groups` (Hausbank-Gruppe der Berater).

Token holen (Beispiel):

```bash
curl -s -X POST http://localhost:8180/realms/foerderkredit/protocol/openid-connect/token \
  -d grant_type=password -d client_id=foerderkredit-demo-cli \
  -d username=berater-nord -d password=demo-passwort
```
