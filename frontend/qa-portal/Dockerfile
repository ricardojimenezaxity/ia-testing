FROM node:24.23.0-bookworm-slim@sha256:f3690d9da7fcdea20facb2f14f08cbd0f6e442164d8b4bae44f11e850597b48f AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-fund --no-audit
COPY angular.json tsconfig*.json ./
COPY src ./src
COPY public ./public
RUN npm run build

FROM nginx:1.28.0-alpine@sha256:09ab424a8c788f8d0fe3a64429f6d19dfa526885c8609b748d0943a75dcb9f8c
ENV KEYCLOAK_ORIGIN=""
COPY --from=build /app/dist/qa-portal/browser /usr/share/nginx/html
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY 40-validate-origin.sh /docker-entrypoint.d/40-validate-origin.sh
RUN sed -i 's/\r$//' /docker-entrypoint.d/40-validate-origin.sh && chmod +x /docker-entrypoint.d/40-validate-origin.sh
EXPOSE 8080
