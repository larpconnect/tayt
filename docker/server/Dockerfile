FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
ARG EXTRA_CA_CERT_PEM=""
RUN if [ -n "$EXTRA_CA_CERT_PEM" ]; then \
      printf '%s\n' "$EXTRA_CA_CERT_PEM" > /usr/local/share/ca-certificates/extra-build-ca.crt \
      && update-ca-certificates \
      && keytool -importcert -noprompt -trustcacerts -cacerts -storepass changeit \
           -alias extra-build-ca -file /usr/local/share/ca-certificates/extra-build-ca.crt; \
    fi

RUN mkdir -p /root/.gradle/init.d \
    && cat <<'EOF' > /root/.gradle/init.d/maven-mirror.gradle
beforeSettings { settings ->
  def mirrorUrl = System.getenv('MAVEN_CENTRAL_MIRROR_URL')
  if (mirrorUrl == null || mirrorUrl.isBlank()) {
    return
  }
  def mirrorUri = URI.create(mirrorUrl.trim())
  if ((mirrorUri.scheme != 'http' && mirrorUri.scheme != 'https')
      || mirrorUri.host == null
      || mirrorUri.host.isBlank()) {
    throw new IllegalArgumentException(
        'MAVEN_CENTRAL_MIRROR_URL must be an absolute http or https URL')
  }
  def configureRepos = { repos ->
    repos.all { repo ->
      if (repo instanceof MavenArtifactRepository) {
        def repoUrl = repo.url.toString()
        if (repoUrl == 'https://repo.maven.apache.org/maven2'
            || repoUrl.startsWith('https://repo.maven.apache.org/maven2/')) {
          repo.url = mirrorUri
        }
      }
    }
    if (repos.findByName('mavenCentralMirror') == null) {
      def mirror = repos.maven {
        name = 'mavenCentralMirror'
        url = mirrorUri
      }
      repos.remove(mirror)
      repos.addFirst(mirror)
    }
  }
  configureRepos(settings.pluginManagement.repositories)
  configureRepos(settings.dependencyResolutionManagement.repositories)
}
EOF

ARG MAVEN_CENTRAL_MIRROR_URL=""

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
COPY database/build.gradle.kts database/build.gradle.kts
COPY migration/build.gradle.kts migration/build.gradle.kts
COPY server/build.gradle.kts server/build.gradle.kts
COPY frontend/build.gradle.kts frontend/build.gradle.kts
COPY integration/build.gradle.kts integration/build.gradle.kts

RUN ./gradlew --no-daemon :migration:dependencies --configuration runtimeClasspath :server:dependencies --configuration runtimeClasspath > /dev/null \
    && ./gradlew --no-daemon :migration:dependencies --configuration errorprone :server:dependencies --configuration errorprone > /dev/null

COPY common/src/main common/src/main
COPY api/src/main api/src/main
COPY database/src/main database/src/main
COPY migration/src/main migration/src/main
COPY server/src/main server/src/main

RUN ./gradlew --no-daemon :migration:installDist :server:installDist -x check \
    && rm -f /workspace/migration/build/install/migration/bin/migration.bat \
    && rm -f /workspace/server/build/install/server/bin/server.bat

FROM eclipse-temurin:25.0.5.1_2-jre-noble AS runtime
RUN groupadd --system --gid 10001 tayt \
    && useradd --system --uid 10001 --gid 10001 --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin tayt

WORKDIR /opt/tayt
COPY --from=build /workspace/migration/build/install/migration /opt/tayt/migration
COPY --from=build /workspace/server/build/install/server /opt/tayt/server
COPY --chmod=0755 docker/server/entrypoint.sh /opt/tayt/entrypoint.sh

USER 10001:10001

EXPOSE 8080 8081

ENTRYPOINT ["/opt/tayt/entrypoint.sh"]
