# Frontend für die Demo im Netz: Stufe 1 baut die statischen Dateien, Stufe 2 liefert sie mit nginx aus.
# Die Adressen von API und Keycloak werden beim BAUEN eingebacken (Vite liest VITE_* zur Build-Zeit).
FROM node:22-alpine AS bauen
WORKDIR /bauen
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_API_URL
ARG VITE_KEYCLOAK_URL
RUN npm run build

FROM nginx:1.27-alpine
# nginx ersetzt ${...} in Dateien unter /etc/nginx/templates beim Start durch Umgebungsvariablen (PORT kommt vom Hosting).
COPY docker/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=bauen /bauen/dist /usr/share/nginx/html
