# PrivChat Zero-Logging Relay Server

Minimal, dependency-free Java 17 RFC 6455 WebSocket relay that forwards end-to-end encrypted envelopes between PrivChat clients without writing any logs to disk.

## Properties
- **No logging in app code**: zero `System.out`/`System.err` logs, no request logs, no IP logs, no payload logs.
- **No logging in containers/proxies**: `docker-compose.yml` sets `logging.driver: "none"`; Caddy and nginx configs discard access/error logs and strip `X-Forwarded-For`, `X-Real-IP`, `Forwarded`, and `User-Agent`.
- **RAM-only short-lived queue**: offline envelopes expire automatically after `RELAY_QUEUE_TTL_SECONDS` (default 600 s), with per-peer (64) and global (4096) caps.
- **Abuse controls**: max frame size (256 KiB), RFC 6455 client masking check, max concurrent connections (512), per-client sliding-window rate limit (60 msgs / 10 s), optional constant-time `RELAY_ACCESS_TOKEN`.
- **No hardcoded domains**: replace `relay.example.invalid` in Caddy/nginx configs with your own domain, or expose strictly as a Tor v3 `.onion` service using `tor-onion-service.torrc`.

## Build & Run (Standalone JDK 17)
```bash
javac RelayServerMain.java
RELAY_BIND_HOST=127.0.0.1 RELAY_PORT=8080 RELAY_ACCESS_TOKEN="change-me" java RelayServerMain
```

## Build & Run (Docker Compose with TLS)
```bash
RELAY_ACCESS_TOKEN="your-secret-token" docker compose up -d --build
```

## Remaining Operational Limitations
- Even with zero application/proxy/container logging, an ISP, hosting provider, or upstream router can observe network timing, connection counts, and approximate packet sizes unless clients connect over Tor (`.onion` or SOCKS5).
- Hosting this relay requires trusting the server OS and host memory not to be swapped or inspected.
