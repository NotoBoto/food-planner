# --- 1. Build-Stage ---
FROM node:24-alpine AS build
WORKDIR /app

# Abhängigkeiten + openapi.json kopieren (wird vom postinstall-Skript benötigt)
COPY package.json package-lock.json openapi.json ./
RUN mkdir -p src/api && npm ci

# Restlichen Frontend-Code kopieren und bauen
COPY . .
RUN npm run build

# --- 2. Runtime-Stage ---
FROM nginx:alpine
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80
