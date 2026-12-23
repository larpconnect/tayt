FROM haproxy:3.4.10-alpine3.25

COPY --chmod=0644 docker/haproxy/haproxy.cfg /usr/local/etc/haproxy/haproxy.cfg

RUN haproxy -c -f /usr/local/etc/haproxy/haproxy.cfg

EXPOSE 8080
