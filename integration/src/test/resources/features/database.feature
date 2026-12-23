Feature: PostgreSQL 19 and PostGIS database infrastructure
  The serving stack runs PostgreSQL 19+ with PostGIS on the internal Compose network,
  requires runtime credentials without committed defaults, isolates database outages from JVM liveness,
  and automatically recovers when PostgreSQL returns.

  Rule: Database engine, PostGIS extension, and port isolation meet infrastructure requirements

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Database container runs PostgreSQL 19 or higher with PostGIS enabled and no host ports
      When the running database engine and PostGIS extension are queried
      Then the database reports PostgreSQL major version 19 or higher
      And PostGIS is installed and reports a valid version
      And the database service publishes no ports to the host

  Rule: Database outages degrade readiness and public health without breaking JVM liveness

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Stopping the database reports 500 DOWN publicly and fails readiness while liveness stays 200
      Given the database container is stopped
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 500 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "DOWN" with no extra fields
      And the internal readiness probe on management port 8081 returns status 503
      And the internal liveness probe on management port 8081 returns status 200

    @tier1
    Scenario: Restarting the database restores 200 UP publicly and recovers readiness automatically
      Given the database container is stopped
      When the database container is started again
      And an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields
      And the internal readiness probe on management port 8081 returns status 200

  Rule: Compose configuration fails closed without runtime database credentials

    @tier2
    Scenario: Compose fails closed when TAYT_DATABASE_PASSWORD is unset
      When Docker Compose evaluates compose.yaml without TAYT_DATABASE_PASSWORD
      Then Compose configuration fails closed referencing "TAYT_DATABASE_PASSWORD"

    @tier2
    Scenario: Compose fails closed when TAYT_DATABASE_PASSWORD is empty
      When Docker Compose evaluates compose.yaml with an empty TAYT_DATABASE_PASSWORD
      Then Compose configuration fails closed referencing "TAYT_DATABASE_PASSWORD"
