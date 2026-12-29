Feature: PostgreSQL 19, PostGIS, and multi-role database infrastructure
  The serving stack runs PostgreSQL 19+ with PostGIS on the internal Compose network,
  runs pre-launch Flyway migrations before starting the server without retaining migration
  or superuser credentials in the server process environment, requires all four role
  credentials without committed defaults, isolates database outages from JVM liveness,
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

  Rule: Pre-launch migrations complete before serving and privileged credentials are absent from the server process

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Running server serves 200 UP after pre-launch migration without migration or superuser credentials in PID 1
      When an external client requests GET "/healthz" through the Front Door Proxy
      And the running server PID 1 environment variable names are inspected
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields
      And the server PID 1 environment contains "TAYT_DATABASE_URL"
      And the server PID 1 environment does not contain "TAYT_DATABASE_MIGRATION_PASSWORD"
      And the server PID 1 environment does not contain "TAYT_DATABASE_MIGRATION_USERNAME"
      And the server PID 1 environment does not contain "TAYT_DATABASE_MIGRATION_CONNECT_RETRIES"
      And the server PID 1 environment does not contain "TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS"
      And the server PID 1 environment does not contain "TAYT_DATABASE_SUPERUSER_PASSWORD"
      And the server PID 1 environment does not contain "TAYT_AUTH_GOOGLE_CLIENT_ID"
      And the server PID 1 environment does not contain "TAYT_AUTH_GOOGLE_CLIENT_SECRET"
      And the server PID 1 environment does not contain "TAYT_AUTH_GOOGLE_ISSUER_URI"
      And the server PID 1 environment does not contain "TAYT_PUBLIC_BASE_URL"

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

  Rule: Compose configuration fails closed without any required role database credential

    @tier2
    Scenario Outline: Compose fails closed when a required role password variable is unset
      When Docker Compose evaluates compose.yaml without "<variable>"
      Then Compose configuration fails closed referencing "<variable>"

      Examples:
        | variable                         |
        | TAYT_DATABASE_SUPERUSER_PASSWORD |
        | TAYT_DATABASE_MIGRATION_PASSWORD |
        | TAYT_DATABASE_ADMIN_PASSWORD     |
        | TAYT_DATABASE_USER_PASSWORD      |

    @tier2
    Scenario Outline: Compose fails closed when a required role password variable is empty
      When Docker Compose evaluates compose.yaml with an empty "<variable>"
      Then Compose configuration fails closed referencing "<variable>"

      Examples:
        | variable                         |
        | TAYT_DATABASE_SUPERUSER_PASSWORD |
        | TAYT_DATABASE_MIGRATION_PASSWORD |
        | TAYT_DATABASE_ADMIN_PASSWORD     |
        | TAYT_DATABASE_USER_PASSWORD      |
