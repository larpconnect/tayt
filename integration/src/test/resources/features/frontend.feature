Feature: Static Web Tier delivery and end-to-end browser health rendering
  The unprivileged Caddy Static Web Tier serves the compiled Skein web application,
  PWA manifest metadata, and RFC 9116 security disclosure behind the HAProxy Front Door Proxy,
  stays reachable when the backend server stops, preserves HTTP 404 for unknown paths,
  and renders live service health status inside headless Chromium.

  Background:
    Given the serving stack is running and ready behind the Front Door Proxy

  Rule: Static bundle metadata, security disclosure, hardening, and strict 404 routing are served cleanly

    @tier1
    Scenario: Web shell, compiled assets, PWA manifest, and security.txt return valid HTTP 200 responses
      When an external client inspects the web shell and linked static metadata through the Front Door Proxy
      Then the web shell, assets, PWA manifest, and RFC 9116 security disclosure return HTTP 200 with valid metadata
      And the frontend service publishes no ports to the host and runs hardened non-root read-only

    @tier2
    Scenario: Frontend internal management port 8081 serves GET /healthz and returns 404 on unknown paths
      When an internal probe queries the frontend management port for "/healthz" and "/unknown"
      Then the frontend internal probe returns status 200 for "/healthz" and status 404 for "/unknown"

    @tier2
    Scenario: Unmapped non-API paths return HTTP 404 without SPA fallback rewrite
      When an external client requests GET "/nonexistent" through the Front Door Proxy
      Then the response status is 404

  Rule: Web shell remains available when the backend server stops while backend routes fall back to 500 DOWN

    @tier1
    Scenario: Stopped backend server keeps GET / available while GET /healthz returns OpenAPI-valid 500 DOWN
      Given the backend server is stopped
      When an external client requests both "/" and "/healthz" through the Front Door Proxy
      Then GET "/" returns status 200 with HTML media type
      And GET "/healthz" returns an OpenAPI-valid status 500 JSON response reporting "DOWN"

    @tier2
    Scenario: Stopped backend server returns 500 DOWN JSON for API routes while unmapped paths remain 404
      Given the backend server is stopped
      When an external client requests paths "/api", "/api/health-probe", and "/nonexistent" through the Front Door Proxy
      Then GET "/api" returns status 500 JSON reporting "DOWN"
      And GET "/api/health-probe" returns status 500 JSON reporting "DOWN"
      And GET "/nonexistent" returns status 404

  Rule: Headless Chromium executes the compiled bundle and renders live health transitions

    @tier1
    Scenario: Healthy serving stack renders UP inside headless Chromium
      Then a headless Chromium browser loading the web shell renders health status "UP"

    @tier1
    Scenario: Degraded backend server renders DOWN inside headless Chromium
      Given the backend server is live but degraded
      Then a headless Chromium browser loading the web shell renders health status "DOWN"

    @tier3
    Scenario: Stopped backend server still loads in headless Chromium and renders DOWN
      Given the backend server is stopped
      Then a headless Chromium browser loading the web shell renders health status "DOWN"
