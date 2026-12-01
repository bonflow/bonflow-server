# Setup guide: BonFlow server behind Caddy (HTTPS)

The apps send waiter PINs and tokens, so a real installation should use HTTPS. This guide sets up
the server, PostgreSQL and the [Caddy](https://caddyserver.com/) reverse proxy with Docker Compose
on one machine in the venue (a mini PC, NAS or small server).

```
phones / station screens ──HTTPS──▶ Caddy :443 ──HTTP──▶ app :8080 ──▶ PostgreSQL
                                     (only port that is exposed)
```

## 1. Prerequisites

- A Linux machine (or any host with Docker) that is always on, with a **fixed IP** in the venue network
  (reserve it in the router's DHCP settings).
- Docker Engine with the Compose plugin (`docker compose version` works).
- The venue Wi-Fi must let the phones reach this machine (no "client isolation" on the access point).
- Ports 80 and 443 free on the machine.

## 2. Get the files

Either clone the repository (the compose file then builds the image locally) ...

```bash
git clone https://github.com/bonflow/bonflow-server.git
cd bonflow-server
```

... or use the published image and only copy `docker-compose.yml`, `docker/caddy/Caddyfile`,
`docker/backup/backup.sh` and `.env.example`. In that case replace `build: .` in the `app` service by

```yaml
    image: ghcr.io/bonflow/bonflow-server:0.1.4   # use the latest release
```

## 3. Configure secrets

```bash
cp .env.example .env
```

Edit `.env`:

| Variable | Value |
|---|---|
| `BONFLOW_DB_PASSWORD` | a long random password (only used between the containers) |
| `BONFLOW_JWT_SECRET` | at least 32 bytes: `openssl rand -base64 48` |
| `BONFLOW_ADMIN_PASSWORD` | password of the first admin login (user `admin`) |
| `BONFLOW_STATION_PASSWORD` | optional shared login for station screens; better create one account per device later under *Konten* |

Keep `.env` private (`chmod 600 .env`) and store a copy somewhere safe, see [backup.md](backup.md).

## 4. Choose the address and certificate

Caddy needs to know the name the phones use. Pick **one** of the options.

### Option A: internal name on the LAN (`bonflow.lan`), Caddy's own CA

No internet and no domain needed. Caddy creates its own certificate authority and signs the
certificate for `bonflow.lan`. This is what the repository's `docker/caddy/Caddyfile` does:

```caddyfile
{
	local_certs
}

bonflow.lan {
	tls internal
	reverse_proxy app:8080
}
```

1. Make the name resolve to the server's IP on all devices: create a DNS entry in the router
   (often *Local DNS* / *Host names*), or as a fallback add `192.168.1.10 bonflow.lan` to the
   hosts file of each device that can do that.
2. Every device must **trust Caddy's root certificate**, otherwise browsers and apps show a
   certificate error. After the first start (step 5) export it:

   ```bash
   docker compose cp proxy:/data/caddy/pki/authorities/local/root.crt ./bonflow-root.crt
   ```

   Install `bonflow-root.crt` on the PCs, station screens and phones (iOS: open the file, install
   the profile, then enable it under *Settings → General → About → Certificate Trust Settings*;
   Android: *Settings → Security → Install a certificate → CA certificate*).

> **The waiter app does not need the certificate installed.** The QR code under *App verbinden* in the
> admin also carries Caddy's root certificate and the app trusts the server with it (set
> `BONFLOW_CA_FILE`). Only browsers and tablets with the web app need the installed certificate.
> A complete guide for an isolated venue network (DHCP, DNS, certificate) is in
> [setup-lan.md](setup-lan.md).

### Option B: a real domain name (no certificate installation on devices)

Use a domain you own, e.g. `bonflow.example.ch`, and let Caddy get a trusted certificate from
Let's Encrypt. Then every device accepts it without installing anything.

```caddyfile
bonflow.example.ch {
	# only if you serve the web app (see "Waiter app in the browser" below)
	redir /app /app/
	handle_path /app/* {
		root * /srv/webapp
		file_server
	}

	handle {
		reverse_proxy app:8080
	}
}
```

(remove the `{ local_certs }` block and `tls internal`)

- **Server reachable from the internet:** point the DNS `A` record at the venue's public IP and
  forward ports 80 and 443 from the router to the server. Caddy obtains and renews the certificate
  by itself.
- **Server only in the LAN:** point the DNS `A` record at the *private* IP (e.g. `192.168.1.10`).
  Let's Encrypt can then not reach the server, so use the DNS challenge, which needs a Caddy build
  with the plugin for your DNS provider (see the
  [Caddy docs on the DNS challenge](https://caddyserver.com/docs/automatic-https#dns-challenge)).

### Option C: plain HTTP for a first test

Only for trying things out in a closed network. Publish the app port directly and skip Caddy:

```yaml
  app:
    ports:
      - "8080:8080"
```

```bash
docker compose up -d db app
```

Never use this for real operation, PINs and tokens travel unencrypted.

## 5. Start

```bash
docker compose up -d --build     # with the published image: docker compose up -d
docker compose ps                # db, app, backup, proxy: "running" / "healthy"
docker compose logs -f app       # wait for "Started BonflowApplication"
```

Flyway creates the database schema on the first start. The app needs about 10 seconds; until then
Caddy answers `502 Bad Gateway`.

## 6. Check

```bash
curl -I https://bonflow.lan/actuator/health     # add -k if the root certificate is not installed yet
```

Open `https://bonflow.lan/admin` and sign in with `admin` and `BONFLOW_ADMIN_PASSWORD`. Then:

1. Create your own admin account under *Konten* and change the password in the top right, the
   `admin` login from `.env` can not change its password in the UI.
2. Enter the master data: areas, tables, printers, stations, categories, articles (or import a
   JSON file from the start page).
3. Create one account with the role `STATION` per station screen. On each screen open
   `https://bonflow.lan/station/<station id>` in a browser in kiosk/fullscreen mode (the link is in
   *Stationen*).
4. In the waiter app enter `https://bonflow.lan` as the server address.

### Waiter app in the browser (optional)

The web build of the waiter app is published as the image `ghcr.io/bonflow/bonflow-app-web`
(built by the release of `bonflow-app`). The same Caddy serves it under `/app/`, so the app and the
API share one origin: no CORS setting is needed and the web app uses the server's address on its
own. Switch it on in `.env`:

```bash
COMPOSE_PROFILES=web
#BONFLOW_WEBAPP_VERSION=0.1.0     # default: latest
```

```bash
docker compose up -d
```

The service `webapp` copies the files of the image into a volume and exits; `proxy` serves them.
Then open `https://bonflow.lan/app/`. An update is `docker compose pull && docker compose up -d`
(or a new `BONFLOW_WEBAPP_VERSION`). The `redir` and `handle_path` blocks are in the repository's
`docker/caddy/Caddyfile` and in the option B example; with your own Caddyfile copy them into your
site block.

**Important:** the web app takes the server address from its own address only if the API answers
there too (same host *and* port). If you serve the files from another port or host than the
server, the web app asks for the server address at the login, and the server needs
`BONFLOW_API_ALLOWED_ORIGINS=<origin of the web app>` (CORS).

#### With your own reverse proxy or NAS (Unraid, Synology, ...)

If you do not use the Caddy of this repository, run the web app behind one small web server that
serves the files **and** forwards everything else to the server. That keeps a single port, the
address needs no input and no CORS setting. Example `docker-compose.yml` part (with the image
`bonflow-server` as service `app`):

```yaml
  webapp:   # copies the web app into the shared volume and exits
    image: ghcr.io/bonflow/bonflow-app-web:latest
    restart: "no"
    volumes:
      - webapp:/target

  web:
    image: caddy:2-alpine
    restart: unless-stopped
    depends_on:
      app:
        condition: service_started
      webapp:
        condition: service_completed_successfully
    ports:
      - "9091:80"            # the one port for admin, app and API
    volumes:
      - ./Caddyfile:/etc/caddy/Caddyfile:ro
      - webapp:/srv/app:ro

volumes:
  webapp:
```

`Caddyfile` next to the compose file:

```caddyfile
:80 {
	redir /app /app/
	handle_path /app/* {
		root * /srv/app
		file_server
	}
	handle {
		reverse_proxy app:8080
	}
}
```

Now `http://<server>:9091/app/` is the web app, `/admin` the admin UI and `/api` the API. Remove
`ports` from the `app` service and, if a TLS proxy runs in front, point it at `web:80` only. Do
not put the volume inside the PostgreSQL data directory; use a named volume or a separate path.
The web app image is only a copier: after the first start the container `webapp` shows
"Exited (0)", that is normal.

Troubleshooting: `docker compose logs webapp` (pull errors mean the package `bonflow-app-web` on
ghcr.io is still private or the app release has not run), and
`docker compose exec web ls /srv/app` should list `index.html`.

## 7. Operation

| Task | Command |
|---|---|
| Logs | `docker compose logs -f app` (or `proxy`, `db`) |
| Stop / start | `docker compose stop` / `docker compose start` |
| Update | pull the new code or change the image tag, then `docker compose pull && docker compose up -d --build`. **Make a backup first**, the app migrates the database on start. |
| Backup / restore | see [backup.md](backup.md) |

The containers have `restart: unless-stopped`, so the stack comes back after a reboot of the machine
as long as the Docker service starts at boot (`sudo systemctl enable docker`).

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Browser: certificate warning | Option A: the root certificate is not installed on that device, or the name does not match the one in the `Caddyfile`. |
| `502 Bad Gateway` right after start | The app is still starting; wait and check `docker compose logs app`. |
| App does not start, message about the signing key | `BONFLOW_JWT_SECRET` is missing or shorter than 32 bytes. |
| Name does not resolve on the phone | DNS entry / hosts file missing, or the phone uses a different DNS server than the router (private DNS, VPN). |
| Station screen shows "Zugriff verweigert" | The account needs the role `STATION`, `ADMIN` or `MANAGER`. |
| Caddy cannot get a certificate (option B) | Ports 80/443 not forwarded, DNS record wrong, or (LAN only) the DNS challenge is not set up: `docker compose logs proxy`. |
| Live updates on the station screen stop | Something between browser and server blocks WebSockets (some proxies/VPNs). Caddy itself proxies them without extra configuration; the screen falls back to polling every 15 seconds. |
