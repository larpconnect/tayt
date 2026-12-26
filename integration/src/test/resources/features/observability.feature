Feature: Structured ECS JSON server logging and OpenTelemetry trace correlation
  The containerized backend server emits single-line Elastic Common Schema JSON logs to standard
  output after pre-launch migrations complete, correlates every public HTTP response via X-Trace-Id,
  continues inbound W3C traceparent headers across the HAProxy Front Door Proxy, keeps internal
  management health probes healthy, avoids OTLP collector connection errors by default, and never
  leaks raw secrets or cookies into structured logs.

  Background:
    Given the serving stack is running and ready behind the Front Door Proxy

  Rule: Public endpoints emit OpenAPI-valid X-Trace-Id correlation headers while internal probes stay healthy

    @tier1
    Scenario: Uncorrelated health and session requests receive distinct 32-hex X-Trace-Id headers with healthy management probes
      When an external client requests GET "/healthz" and GET "/api/auth/session" without a traceparent header
      Then both uncorrelated responses return OpenAPI-valid HTTP 200 with distinct 32-hex lowercase X-Trace-Id headers
      And the internal liveness probe on management port 8081 returns status 200
      And the internal readiness probe on management port 8081 returns status 200

  Rule: Inbound W3C traceparent headers propagate into X-Trace-Id responses and correlated ECS JSON server logs

    @tier1
    Scenario: Health and session requests with inbound W3C traceparent echo the caller traceId in X-Trace-Id
      When an external client requests GET "/healthz" and GET "/api/auth/session" with W3C traceparent trace "4bf92f3577b34da6a3ce929d0e0e4736" and parent span "00f067aa0ba902b7"
      Then both correlated responses return OpenAPI-valid HTTP 200 echoing X-Trace-Id "4bf92f3577b34da6a3ce929d0e0e4736"

    @tier1
    Scenario: Cross-site logout warning correlates inbound W3C traceparent to single-line ECS JSON stdout without leaking secrets
      When an external client triggers a cross-site logout warning with W3C traceparent trace "8c1d4e7f9a2b3c5d6e7f8091a2b3c4d5" and parent span "1122334455667788" carrying probe session cookie "secret-probe-session-cookie-9f8e7d"
      Then the traced warning response returns OpenAPI-valid HTTP 403 problem details echoing X-Trace-Id "8c1d4e7f9a2b3c5d6e7f8091a2b3c4d5"
      And the server container stdout contains a correlated ECS JSON "WARN" record for trace "8c1d4e7f9a2b3c5d6e7f8091a2b3c4d5" with a child span distinct from "1122334455667788"
      And the inspected server ECS JSON logs leak neither probe secrets nor database credentials

    @tier2
    Scenario: Invalid OIDC callback warning correlates inbound W3C traceparent to single-line ECS JSON stdout without leaking OAuth parameters or cookies
      When an external client triggers an invalid OIDC callback warning with W3C traceparent trace "9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d" and parent span "aabbccddeeff0011" carrying probe state "secret-probe-state-xyz" and binding cookie "secret-probe-binding-xyz"
      Then the traced warning response returns OpenAPI-valid HTTP 401 problem details echoing X-Trace-Id "9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d"
      And the server container stdout contains a correlated ECS JSON "WARN" record for trace "9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d" with a child span distinct from "aabbccddeeff0011"
      And the inspected server ECS JSON logs leak neither probe secrets nor database credentials

  Rule: Container stdout after pre-launch migration contains exclusively single-line ECS JSON without OTLP export errors

    @tier1
    Scenario: All post-migration server stdout lines are valid single-line ECS JSON with zero OTLP connection errors
      When the server container stdout log stream is inspected after pre-launch migration completes
      Then every post-migration server stdout line parses as a single-line ECS JSON object for service "tayt-server"
      And the server container stdout contains zero OTLP collector connection errors and zero plain-text test logback fallback lines
      And the inspected server ECS JSON logs leak neither probe secrets nor database credentials
