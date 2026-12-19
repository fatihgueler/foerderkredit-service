# Keycloak für die Demo im Netz (z. B. Railway). Lokal nutzt docker-compose.yml das Realm-File unverändert.
# Hier wird das Realm beim Bauen umgeschrieben, damit nichts Bekanntes im Netz steht:
#  - der Demo-Client mit Passwort-Flow (foerderkredit-demo-cli) entfällt
#  - die Adresse des Frontends kommt aus der Umgebungsvariable FRONTEND_URL
#  - das Passwort aller Demo-Benutzer kommt aus der Umgebungsvariable DEMO_PASSWORT (nicht im Repository)
# Keycloak ersetzt ${...} im Realm-File beim Import durch Umgebungsvariablen.
FROM alpine:3.20 AS realm
RUN apk add --no-cache jq
COPY foerderkredit-realm.json /realm.json
RUN jq '.clients |= map(select(.clientId != "foerderkredit-demo-cli")) \
      | (.clients[] | select(.clientId == "foerderkredit-frontend")) |= \
          (.redirectUris = ["${FRONTEND_URL}/*"] | .webOrigins = ["${FRONTEND_URL}"] \
           | .attributes["post.logout.redirect.uris"] = "${FRONTEND_URL}/*") \
      | (.users[].credentials[].value) = "${DEMO_PASSWORT}"' /realm.json > /realm-netz.json

FROM quay.io/keycloak/keycloak:26.6
COPY --from=realm /realm-netz.json /opt/keycloak/data/import/foerderkredit-realm.json
# start-dev: einfacher Modus mit eingebauter Datenbank. Nur für die Demo; bei jedem Start wird das Realm neu importiert.
ENTRYPOINT ["/opt/keycloak/bin/kc.sh"]
CMD ["start-dev", "--import-realm"]
