FROM node:26.15.1-trixie-slim AS build
ARG EXTRA_CA_CERT_PEM=""
RUN if [ -n "$EXTRA_CA_CERT_PEM" ]; then \
      if ! command -v update-ca-certificates >/dev/null 2>&1; then \
        apt-get update \
        && apt-get install -y --no-install-recommends ca-certificates \
        && rm -rf /var/lib/apt/lists/*; \
      fi \
      && printf '%s\n' "$EXTRA_CA_CERT_PEM" > /usr/local/share/ca-certificates/extra-build-ca.crt \
      && update-ca-certificates; \
    fi

WORKDIR /workspace
COPY api/src/main/resources/openapi/openapi.json api/src/main/resources/openapi/openapi.json
COPY frontend/package.json frontend/package-lock.json frontend/

WORKDIR /workspace/frontend
RUN if [ -f /usr/local/share/ca-certificates/extra-build-ca.crt ]; then \
      NODE_EXTRA_CA_CERTS=/usr/local/share/ca-certificates/extra-build-ca.crt npm ci; \
    else \
      npm ci; \
    fi

COPY frontend/tsconfig.json frontend/biome.json frontend/vite.config.ts frontend/index.html ./
COPY frontend/scripts/ scripts/
COPY frontend/public/ public/
COPY frontend/src/ src/

RUN npm run openapi:check && npm run typecheck && npm run build

FROM caddy:2.11.9-alpine AS runtime
RUN addgroup -S -g 10001 tayt \
    && adduser -S -D -H -u 10001 -s /sbin/nologin -G tayt tayt

ENV XDG_DATA_HOME=/tmp/caddy/data
ENV XDG_CONFIG_HOME=/tmp/caddy/config

COPY --chmod=0644 docker/frontend/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /workspace/frontend/build/dist /srv/tayt/www
RUN chmod -R a+rX /srv/tayt/www \
    && caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile

USER 10001:10001

EXPOSE 8080 8081

CMD ["caddy", "run", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"]
