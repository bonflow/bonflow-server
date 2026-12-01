# Finding the server from the app

The app asks for the server address on the first start. Three ways to fill it in:

1. **List "Server im Netzwerk"**: the app searches the local network for `_bonflow._tcp` (mDNS / DNS-SD)
   and lists every BonFlow server it finds, with its name. One tap connects.
2. **QR code**: admin → "App verbinden" shows the address as a QR code; in the app choose
   "QR-Code scannen". Works without multicast, e.g. in a separate Wi-Fi.
3. **By hand**: type the address (e.g. `bonflow.lan`).

## Announcing the server (mDNS)

| Setting (environment)        | Meaning                                                                  |
|------------------------------|--------------------------------------------------------------------------|
| `BONFLOW_DISCOVERY_ENABLED`  | `true` announces from the server itself (plain `java -jar`, host network) |
| `BONFLOW_DISCOVERY_NAME`     | name shown in the list, e.g. the name of the venue (default `BonFlow`)   |
| `BONFLOW_PUBLIC_URL`         | address the app should use, e.g. `https://bonflow.lan` (the proxy)       |

Without `BONFLOW_PUBLIC_URL` the app uses the IP address and port it found the server at. With the Caddy
proxy of `docker-compose.yml` set it, otherwise the app would speak plain HTTP to the wrong port.

### Docker

Multicast does not leave a Docker network (neither the default bridge nor a network defined in the compose
file), so the server container cannot announce itself. `docker-compose.yml` therefore has a small `announce`
service in the **host network** (built once from `docker/announce/Dockerfile`, which needs internet; it runs offline
afterwards): set `COMPOSE_PROFILES=discovery` (comma separated with `web` if both are used),
`BONFLOW_DISCOVERY_NAME` and `BONFLOW_PUBLIC_URL` in `.env` and run `docker compose up -d`. Check with
`docker compose logs announce`.

### Limits

- Some routers / access points block multicast between Wi-Fi and cable or between guest networks and the LAN:
  then the list stays empty. Use the QR code or type the address.
- The browser (web app) cannot search the network; it uses the server it was loaded from.
- iOS asks once for permission to use the local network.
