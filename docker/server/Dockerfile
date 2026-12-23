FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
ARG EXTRA_CA_CERT_PEM=""
RUN if [ -n "$EXTRA_CA_CERT_PEM" ]; then \
      printf '%s\n' "$EXTRA_CA_CERT_PEM" > /usr/local/share/ca-certificates/extra-build-ca.crt \
      && update-ca-certificates \
      && keytool -importcert -noprompt -trustcacerts -cacerts -storepass changeit \
           -alias extra-build-ca -file /usr/local/share/ca-certificates/extra-build-ca.crt; \
    fi

WORKDIR /workspace

COPY gradlew ./
COPY gradle/wrapper/ gradle/wrapper/
COPY gradle/libs.versions.toml gradle/libs.versions.toml
COPY settings.gradle.kts gradle.properties build.gradle.kts ./
COPY build-logic/ build-logic/
COPY config/ config/
COPY parent/build.gradle.kts parent/build.gradle.kts
COPY bom/build.gradle.kts bom/build.gradle.kts
COPY test/build.gradle.kts test/build.gradle.kts
COPY common/build.gradle.kts common/build.gradle.kts
COPY api/build.gradle.kts api/build.gradle.kts
COPY server/build.gradle.kts server/build.gradle.kts
COPY integration/build.gradle.kts integration/build.gradle.kts

RUN ./gradlew --no-daemon :server:dependencies --configuration runtimeClasspath > /dev/null \
    && ./gradlew --no-daemon :server:dependencies --configuration errorprone > /dev/null

COPY common/src/main common/src/main
COPY api/src/main api/src/main
COPY server/src/main server/src/main

RUN ./gradlew --no-daemon :server:installDist -x check \
    && rm -f /workspace/server/build/install/server/bin/server.bat

FROM eclipse-temurin:25.0.5.1_2-jre-noble AS runtime
RUN groupadd --system tayt \
    && useradd --system --gid tayt --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin tayt

WORKDIR /opt/tayt
COPY --from=build /workspace/server/build/install/server /opt/tayt

USER tayt:tayt

EXPOSE 8080 8081

ENTRYPOINT ["/opt/tayt/bin/server"]
