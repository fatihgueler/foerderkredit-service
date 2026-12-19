/** Adressen, über Umgebungsvariablen (Vite: VITE_...) änderbar. Die Standardwerte passen zu docker-compose.yml. */
export const config = {
  apiUrl: import.meta.env.VITE_API_URL ?? "http://localhost:8080",
  keycloakUrl: import.meta.env.VITE_KEYCLOAK_URL ?? "http://localhost:8180",
  realm: import.meta.env.VITE_KEYCLOAK_REALM ?? "foerderkredit",
  clientId: import.meta.env.VITE_KEYCLOAK_CLIENT ?? "foerderkredit-frontend",
};
