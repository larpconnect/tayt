FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
WORKDIR /opt/oidc-stub
COPY OidcStubServer.java .
RUN javac OidcStubServer.java

FROM eclipse-temurin:25.0.5.1_2-jre-noble
WORKDIR /opt/oidc-stub
COPY --from=build /opt/oidc-stub/*.class /opt/oidc-stub/
EXPOSE 9000
ENTRYPOINT ["java", "OidcStubServer"]
