Feature: Serving infrastructure healthcheck and edge isolation
  External clients query service health exclusively through the HAProxy Front Door Proxy,
  which enforces the OpenAPI 3.1 health contract, denies internal Actuator routes at the edge,
  and synthesizes an OpenAPI-conformant DOWN response whenever the backend server is unreachable.

  Background:
    Given the serving stack is running and ready behind the Front Door Proxy

  Rule: Core health verification, degradation, fallback, and edge denial work end-to-end

    @tier1
    Scenario: Healthy serving stack reports UP with HTTP 200
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields

    @tier1
    Scenario: Live but degraded backend server reports DOWN with HTTP 500
      Given the backend server is live but degraded
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 500 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "DOWN" with no extra fields

    @tier1
    Scenario: Stopped backend server triggers an OpenAPI-valid 500 DOWN JSON fallback
      Given the backend server is stopped
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 500 with JSON media type
      And the response body is JSON rather than an HTML gateway error
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "DOWN" with no extra fields

    @tier1
    Scenario: Core Actuator paths are denied at the Front Door Proxy
      When an external client queries the following internal paths through the Front Door Proxy:
        | /actuator                 |
        | /actuator/health/liveness |
      Then every queried internal path is denied with status 403

  Rule: Edge boundaries, HTTP methods, idempotency, topology, and closed schemas are enforced

    @tier2
    Scenario Outline: External requests to Actuator paths are denied with HTTP 403
      When an external client requests GET "<path>" through the Front Door Proxy
      Then the Front Door Proxy denies the request with status 403

      Examples:
        | path                       |
        | /actuator                  |
        | /actuator/                 |
        | /actuator/health           |
        | /actuator/health/liveness  |
        | /actuator/health/readiness |
        | /actuator/env              |

    @tier2
    Scenario: Unknown public paths return HTTP 404 without falling back to health DOWN
      When an external client requests GET "/nonexistent" through the Front Door Proxy
      Then the response status is 404

    @tier2
    Scenario Outline: Unsupported HTTP methods on /healthz are rejected with HTTP 405
      When an external client sends <method> "/healthz" through the Front Door Proxy
      Then the response status is 405

      Examples:
        | method |
        | POST   |
        | PUT    |
        | DELETE |

    @tier2
    Scenario: Repeated degradation activation remains idempotently DOWN with HTTP 500
      Given the backend server has been marked degraded repeatedly
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 500 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "DOWN" with no extra fields

    @tier2
    Scenario: Repeated degradation clearing remains idempotently UP with HTTP 200
      Given backend server degradation has been cleared repeatedly
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields

    @tier2
    Scenario: Only the Front Door Proxy publishes a host-reachable port
      When the running Compose stack port bindings are inspected
      Then the Front Door Proxy publishes port 8080 to the host
      And the frontend service publishes no ports to the host
      And the backend server publishes no ports to the host
      And the database service publishes no ports to the host

    @tier2
    Scenario: Healthy and degraded /healthz responses enforce JSON media type and closed schemas
      When an external client queries "/healthz" across healthy and degraded states
      Then both healthy and degraded responses enforce JSON media type and closed OpenAPI 3.1 schemas

  Rule: Cross-feature port isolation, recovery, and edge denial hold across state transitions

    @tier3
    Scenario: Live degradation reports 500 DOWN publicly while management liveness stays 200 and public port hides Actuator
      Given the backend server is live but degraded
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 500 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "DOWN" with no extra fields
      And the internal liveness probe on management port 8081 returns status 200
      And the internal public port 8080 does not serve Actuator liveness probes

    @tier3
    Scenario: Clearing live degradation restores 200 UP while Actuator routes remain denied
      Given the backend server has recovered from live degradation
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields
      And requesting GET "/actuator/health/liveness" through the Front Door Proxy is denied with status 403

    @tier3
    Scenario: Restarting a stopped backend server restores 200 UP while Actuator routes remain denied
      Given the backend server has recovered after an unexpected stop
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields
      And requesting GET "/actuator/health/liveness" through the Front Door Proxy is denied with status 403

  Rule: Operator workflows, concurrent clients, and multi-state security sweeps remain reliable

    @tier4
    Scenario: Graceful-drain deployment workflow transitions cleanly through UP, degraded DOWN, and UP recovery
      When an operator performs a graceful drain and recovery cycle on the backend server
      Then the graceful drain workflow observes OpenAPI-valid 200 UP, 500 DOWN with healthy liveness, and 200 UP recovery

    @tier4
    Scenario: Sudden backend outage and restart incident recovers cleanly with JSON 500 fallback
      When the backend server experiences a sudden outage and restarts
      Then the outage recovery workflow observes OpenAPI-valid 200 UP, JSON 500 DOWN, and 200 UP recovery

    @tier4
    Scenario: Concurrent health checks all return OpenAPI-valid 200 UP responses
      When 16 external clients concurrently request GET "/healthz" through the Front Door Proxy
      Then every concurrent response has status 200 with JSON media type
      And every concurrent response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And every concurrent response reports health status "UP" with no extra fields

    @tier4
    Scenario: Edge security boundary denies Actuator routes across healthy and degraded states
      When an external client sweeps internal paths across healthy and degraded server states:
        | /actuator                 |
        | /actuator/health          |
        | /actuator/health/liveness |
        | /actuator/env             |
      Then every queried internal path is denied with status 403

  Rule: Adversarial edge hardening and internal readiness consistency hold under obfuscation, outage, and drain

    @tier5
    Scenario: Obfuscated Actuator paths are denied at the Front Door Proxy with HTTP 403
      When an external client queries the following internal paths through the Front Door Proxy:
        | //actuator/health               |
        | /./actuator/health              |
        | /foo/../actuator/health         |
        | /%61ctuator/health              |
        | /actuator;v=1/health            |
        | /actuator%2fhealth              |
        | /foo/..;/actuator/health        |
        | /ACTUATOR/health                |
        | /actuator?foo=1                 |
        | /actuator;a=%00/health          |
        | /actuator/health/liveness;a=%00 |
        | /%61ctuator;a=%00/health        |
      Then every queried internal path is denied with status 403

    @tier5
    Scenario Outline: Non-GET requests to obfuscated Actuator paths are denied with HTTP 403
      When an external client sends <method> "<path>" through the Front Door Proxy
      Then the Front Door Proxy denies the request with status 403

      Examples:
        | method | path                 |
        | HEAD   | /%61ctuator/health   |
        | POST   | /%61ctuator/health   |
        | HEAD   | /actuator;v=1/health |
        | POST   | /actuator;v=1/health |

    @tier5
    Scenario: Non-Actuator prefix lookalike paths are not falsely denied at the Front Door Proxy
      When an external client requests GET "/actuator-docs" through the Front Door Proxy
      Then the response status is 404

    @tier5
    Scenario: Standard and obfuscated Actuator paths still return HTTP 403 when the backend server is stopped
      Given the backend server is stopped
      When an external client queries the following internal paths through the Front Door Proxy:
        | /actuator/health   |
        | /%61ctuator/health |
        | //actuator/health  |
      Then every queried internal path is denied with status 403

    @tier5
    Scenario: Graceful drain fails internal readiness with 503 while keeping liveness 200 and recovers when cleared
      Given the backend server is live but degraded
      When an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 500 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "DOWN" with no extra fields
      And the internal liveness probe on management port 8081 returns status 200
      And the internal readiness probe on management port 8081 returns status 503
      When live degradation is cleared on the backend server
      And an external client requests GET "/healthz" through the Front Door Proxy
      Then the response status is 200 with JSON media type
      And the response conforms to the OpenAPI 3.1 contract for GET "/healthz"
      And the reported health status is "UP" with no extra fields
      And the internal readiness probe on management port 8081 returns status 200
