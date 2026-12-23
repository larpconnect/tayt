FROM postgres:19.0-trixie

ARG EXTRA_CA_CERT_PEM=""
RUN if [ -n "$EXTRA_CA_CERT_PEM" ]; then \
      if ! command -v update-ca-certificates >/dev/null 2>&1; then \
        apt-get update \
        && apt-get install -y --no-install-recommends ca-certificates \
        && rm -rf /var/lib/apt/lists/*; \
      fi \
      && mkdir -p /usr/local/share/ca-certificates \
      && printf '%s\n' "$EXTRA_CA_CERT_PEM" > /usr/local/share/ca-certificates/extra-build-ca.crt \
      && update-ca-certificates; \
    fi

RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends \
      postgresql-19 \
      postgresql-client-19 \
      postgresql-19-postgis-3 \
      postgresql-19-postgis-3-scripts; \
    rm -rf /var/lib/apt/lists/*

COPY --chmod=0755 docker/database/initdb/05-roles.sh /docker-entrypoint-initdb.d/05-roles.sh
COPY --chmod=0644 docker/database/initdb/10-postgis.sql /docker-entrypoint-initdb.d/10-postgis.sql
