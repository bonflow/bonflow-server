# Anleitung: BonFlow im eigenen, abgeschotteten Netzwerk (ohne Internet)

Diese Anleitung richtet ein komplettes Lokal-Netz ein: **ein Linux-PC als Server**, ein Switch, ein
Access Point. Das Netz ist nur für BonFlow da (Server, Handys/Tablets, Küchenbildschirme, Bondrucker)
und hat kein Internet. Alles läuft mit **HTTPS** unter `https://bonflow.lan`.

```
                       ┌────────────────────────────────────┐
 Handys, Tablets  ─WLAN─┤ Access Point  192.168.50.2         │
                       └──────────────┬─────────────────────┘
 Bondrucker  ──────────┐              │
 Küchenbildschirm ─────┼──── Switch ──┘
                       │        │
                       └────────┤ Linux-PC (Server)  192.168.50.1
                                │   dnsmasq : DHCP + DNS  (bonflow.lan → 192.168.50.1)
                                │   Docker  : Caddy (HTTPS) → BonFlow → PostgreSQL
```

Wer was macht:

| Teil | Aufgabe |
|---|---|
| **dnsmasq** (auf dem Server) | verteilt IP-Adressen (DHCP) und löst `bonflow.lan` auf die Server-IP auf (DNS) |
| **Caddy** (Docker) | HTTPS mit einem eigenen Zertifikat (eigene Zertifizierungsstelle, «CA») |
| **BonFlow-Server** (Docker) | die Anwendung, dazu PostgreSQL |
| **announce** (Docker) | meldet den Server im WLAN an, damit die App ihn in einer Liste findet |
| **QR-Code im Admin** | gibt der App Adresse **und** Zertifikat: auf den Handys muss nichts installiert werden |

Verwendete Adressen (anpassbar, dann überall gleich ersetzen):

| Was | Wert |
|---|---|
| Netz | `192.168.50.0/24` |
| Server | `192.168.50.1` |
| Access Point | `192.168.50.2` |
| Bondrucker / Geräte mit fester IP | `192.168.50.20` bis `192.168.50.99` |
| DHCP-Bereich (Handys, Laptops) | `192.168.50.100` bis `192.168.50.199` |
| Name | `bonflow.lan` |

## 1. Hardware und Verkabelung

- **Server:** ein kleiner Linux-PC (Mini-PC, 4 GB RAM, SSD) mit einem Netzwerkanschluss. Möglichst an
  einer unterbrechungsfreien Stromversorgung (USV).
- **Switch** und **Access Point** an den Switch, der Server ebenfalls. Drucker und feste Bildschirme
  per Kabel an den Switch.
- **Access Point:** Betriebsart «Access Point» bzw. «Bridge», **DHCP-Server aus**, **Client-Isolation
  aus** (sonst sehen die Handys den Server nicht), WPA2/WPA3 mit eigenem Passwort. Gib ihm die feste IP
  `192.168.50.2` (Standard-Gateway und DNS dort leer lassen oder `192.168.50.1`).
- **Ein Router ist nicht nötig.** Dieses Netz hat bewusst keine Verbindung ins Internet.

> **Für die Installation braucht der Server einmal Internet** (Pakete und Docker-Images laden). Schliesse
> ihn dafür zuerst an einen normalen Router an (Schritt 2 bis 4) und erst danach an das abgeschottete
> Netz (Schritt 5). Später ist Internet nur noch für Updates nötig, siehe Schritt 14.

## 2. Linux installieren

1. **Ubuntu Server 24.04 LTS** installieren (andere Debian-artige Systeme gehen auch). Beim
   Installieren «OpenSSH server» anwählen.
2. Per SSH anmelden und aktualisieren:

   ```bash
   sudo apt update && sudo apt -y upgrade
   sudo timedatectl set-timezone Europe/Zurich
   ```

3. Den Namen der Netzwerkkarte merken, er wird gleich gebraucht:

   ```bash
   ip -br link
   ```

   Zum Beispiel `enp3s0`. In den folgenden Dateien steht überall `enp3s0`: durch deinen Namen ersetzen.

## 3. Software installieren

```bash
sudo apt -y install git curl dnsutils dnsmasq chrony openssl
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
```

Danach einmal abmelden und wieder anmelden (damit `docker` ohne `sudo` geht). Prüfen:

```bash
docker compose version
```

`dnsmasq` meldet bei der Installation vielleicht einen Fehler beim Start (Port 53 ist belegt). Das ist
in Ordnung, es wird in Schritt 6 eingerichtet.

## 4. BonFlow holen und alles vorab laden

Solange noch Internet da ist:

```bash
sudo mkdir -p /opt/bonflow && sudo chown $USER /opt/bonflow
git clone https://github.com/bonflow/bonflow-server.git /opt/bonflow
cd /opt/bonflow
mkdir -p ca backups
docker compose --profile web --profile discovery pull
docker compose --profile discovery build announce
```

Das lädt PostgreSQL, Caddy, den BonFlow-Server, die Web-App und baut den kleinen Dienst `announce`.
Danach braucht der Server **kein Internet mehr**.

## 5. Feste IP und Netzwerk umstellen

Jetzt bekommt der Server seine feste Adresse im abgeschotteten Netz.

1. Die Konfiguration der Installation ablösen:

   ```bash
   sudo mv /etc/netplan/50-cloud-init.yaml /root/50-cloud-init.yaml.bak
   echo 'network: {config: disabled}' | sudo tee /etc/cloud/cloud.cfg.d/99-disable-network-config.cfg
   ```

2. Neue Datei `/etc/netplan/01-bonflow.yaml` (mit `sudo nano`):

   ```yaml
   network:
     version: 2
     ethernets:
       enp3s0:
         dhcp4: false
         dhcp6: false
         addresses: [192.168.50.1/24]
   ```

   ```bash
   sudo chmod 600 /etc/netplan/01-bonflow.yaml
   ```

3. Das Netzwerkkabel in den Switch des abgeschotteten Netzes stecken (SSH-Verbindung bricht ab, der
   Rechner ist danach nur noch unter `192.168.50.1` erreichbar, z. B. von einem Laptop am
   Switch mit fester IP `192.168.50.10`, oder direkt an Tastatur und Bildschirm). Dann anwenden:

   ```bash
   sudo netplan apply
   ip -br addr show enp3s0      # zeigt 192.168.50.1/24
   ```

4. Der Server soll seinen eigenen Namen kennen (für Tests auf dem Server selbst):

   ```bash
   echo '192.168.50.1 bonflow.lan' | sudo tee -a /etc/hosts
   ```

## 6. dnsmasq: DHCP und DNS

Datei `/etc/dnsmasq.d/bonflow.conf` (mit `sudo nano`):

```
# Nur auf der Netzwerkkarte des BonFlow-Netzes
interface=enp3s0
bind-dynamic

# Name des Netzes; alles *.lan wird nur hier beantwortet
domain=lan
local=/lan/
expand-hosts
no-resolv
no-poll

# DHCP: Handys und Laptops bekommen 100 bis 199
dhcp-authoritative
dhcp-range=192.168.50.100,192.168.50.199,255.255.255.0,12h
# kein Standard-Gateway (es gibt kein Internet), DNS ist der Server
dhcp-option=option:router
dhcp-option=option:dns-server,192.168.50.1
dhcp-option=option:domain-search,lan

# Der Name des BonFlow-Servers
address=/bonflow.lan/192.168.50.1

# Geräte mit fester IP, z. B. Bondrucker (MAC-Adresse steht auf dem Gerät)
#dhcp-host=aa:bb:cc:dd:ee:01,192.168.50.20,drucker-buffet
#dhcp-host=aa:bb:cc:dd:ee:02,192.168.50.21,drucker-kueche
```

Starten und prüfen:

```bash
sudo systemctl enable dnsmasq
sudo systemctl restart dnsmasq
systemctl status dnsmasq --no-pager     # active (running)
dig +short @192.168.50.1 bonflow.lan    # 192.168.50.1
```

Bondrucker bekommen entweder eine feste IP direkt am Drucker (Bereich 20 bis 99, ausserhalb von DHCP)
oder per `dhcp-host` eine feste Zuteilung. Diese IP trägst du später im Admin unter *Drucker* ein.

## 7. Konfiguration von BonFlow

```bash
cd /opt/bonflow
cat > .env <<EOF
BONFLOW_DB_PASSWORD=$(openssl rand -hex 24)
BONFLOW_JWT_SECRET=$(openssl rand -base64 48)
BONFLOW_ADMIN_PASSWORD=HIER-EIN-LANGES-PASSWORT-SETZEN
TZ=Europe/Zurich

# Die Adresse, die die App verwenden soll (und die der QR-Code enthält)
BONFLOW_PUBLIC_URL=https://bonflow.lan
# So heisst der Server in der Liste der App
BONFLOW_DISCOVERY_NAME=Restaurant Beispiel

# Zertifikat der eigenen CA, wird für den QR-Code gebraucht (Schritt 9)
BONFLOW_CA_FILE=/ca/root.crt

# Web-App der Kellner (https://bonflow.lan/app/) und Ankündigung im WLAN
COMPOSE_PROFILES=web,discovery
EOF
chmod 600 .env
nano .env        # BONFLOW_ADMIN_PASSWORD und BONFLOW_DISCOVERY_NAME anpassen
```

Sichere eine Kopie der Datei `.env` an einem anderen Ort (Passwortmanager). Ohne
`BONFLOW_DB_PASSWORD` und `BONFLOW_JWT_SECRET` kommst du nicht mehr an die Daten bzw. alle Anmeldungen
werden ungültig.

### Caddyfile

Die Datei `docker/caddy/Caddyfile` ist schon richtig. Zur Kontrolle, so muss sie aussehen (bei einem
anderen Namen ersetzt du `bonflow.lan`):

```caddyfile
{
	local_certs
}

bonflow.lan {
	tls internal

	redir /app /app/
	handle_path /app/* {
		root * /srv/webapp
		file_server
	}

	# Zertifikat der eigenen CA zum Herunterladen (für Browser und Tablets)
	handle /ca.crt {
		rewrite * /root.crt
		root * /data/caddy/pki/authorities/local
		header Content-Type application/x-x509-ca-cert
		file_server
	}

	handle {
		reverse_proxy app:8080
	}
}
```

`tls internal` heisst: Caddy erzeugt beim ersten Start eine eigene Zertifizierungsstelle und stellt
das Zertifikat für `bonflow.lan` selbst aus und erneuert es automatisch, ganz ohne Internet.

## 8. Starten

```bash
cd /opt/bonflow
docker compose up -d
docker compose ps
docker compose logs -f app       # warten bis "Started BonflowApplication" (rund 10 Sekunden), dann Strg+C
docker compose logs announce     # "Announcing 'Restaurant Beispiel' on 192.168.50.1:443 ..."
```

Alle Dienste müssen `running` bzw. `healthy` sein (`webapp` beendet sich nach dem Kopieren, das ist
normal). Die Dienste starten nach einem Neustart des PCs von selbst.

## 9. Zertifikat für den QR-Code bereitstellen

Das Root-Zertifikat der Caddy-CA liegt im Caddy-Container. Einmalig in den Ordner `ca` kopieren, den der
BonFlow-Server liest:

```bash
cd /opt/bonflow
docker compose cp proxy:/data/caddy/pki/authorities/local/root.crt ./ca/root.crt
chmod 644 ca/root.crt
```

Ein Neustart ist nicht nötig. (Die Datei ist öffentlich und enthält keinen geheimen Schlüssel.)

> **Wichtig:** Das Zertifikat gehört zum Docker-Volume `caddy-data`. Geht das Volume verloren (z. B.
> `docker compose down -v`), erzeugt Caddy eine **neue** CA und alle Geräte müssen den QR-Code neu
> scannen. Das Volume also nie mit `-v` löschen, und bei einer Datensicherung des Servers mitsichern.

## 10. Admin öffnen

1. Mit einem Laptop oder Tablet ins WLAN des Access Points. Es bekommt eine Adresse `192.168.50.1xx`.
2. Im Browser `https://bonflow.lan/admin` öffnen. Der Browser warnt, solange das Zertifikat nicht
   installiert ist. Zwei Möglichkeiten:
   - Warnung wegklicken (nur für den ersten Test), oder
   - das Zertifikat installieren: unter *Admin → App verbinden* («Zertifikat herunterladen») oder direkt
     `https://bonflow.lan/ca.crt` laden und als vertrauenswürdige Stammzertifizierungsstelle
     installieren:
     - **Windows:** Datei doppelklicken → Zertifikat installieren → «Lokaler Computer» →
       «Vertrauenswürdige Stammzertifizierungsstellen».
     - **macOS:** Datei doppelklicken → Schlüsselbund «System» → Zertifikat öffnen → «Vertrauen» →
       «Immer vertrauen».
     - **iPad/iPhone (Browser):** Datei laden, *Einstellungen → Profil geladen → Installieren*, dann
       *Einstellungen → Allgemein → Info → Zertifikatsvertrauenseinstellungen* → aktivieren.
     - **Android (Browser):** *Einstellungen → Sicherheit → Weitere Einstellungen → Verschlüsselung und
       Anmeldedaten → Zertifikat installieren → CA-Zertifikat*.
     - **Firefox** hat einen eigenen Speicher: *Einstellungen → Datenschutz & Sicherheit →
       Zertifikate anzeigen → Zertifizierungsstellen → Importieren*.
3. Mit `admin` und `BONFLOW_ADMIN_PASSWORD` anmelden. Danach, wie in [setup-caddy.md](setup-caddy.md)
   beschrieben: eigenes Admin-Konto unter *Konten* anlegen, Bereiche, Tische, Drucker (mit den festen IPs
   aus Schritt 6), Stationen und Artikel erfassen.

## 11. Die Kellner-App verbinden

Die App (Android/iOS) braucht **keine** Zertifikatsinstallation:

1. Das Handy ins WLAN des Access Points einbinden. Bestätigen, wenn Android meldet «Keine
   Internetverbindung, trotzdem verbunden bleiben» (und die mobilen Daten für diese Geräte ausschalten,
   damit Android nicht versucht, über das Mobilnetz auszuweichen).
2. Im Admin *App verbinden* öffnen und den QR-Code auf dem Bildschirm lassen.
3. In der App beim Server-Dialog auf **«QR-Code scannen»** tippen und den Code scannen. Die App
   verbindet sich und merkt sich dabei das Zertifikat dieses Servers.

Alternativ erscheint der Server nach einigen Sekunden in der Liste **«Server im Netzwerk»**. Das
Antippen funktioniert aber erst nach dem Scannen des QR-Codes, solange die App dem Zertifikat noch
nicht vertraut. Für den allerersten Kontakt eines Geräts also immer den QR-Code verwenden.

Die Web-App der Kellner läuft unter `https://bonflow.lan/app/` (nur mit installiertem Zertifikat im
Browser, siehe Schritt 10). Stationsbildschirme öffnen `https://bonflow.lan/station/<Nummer>` im
Vollbild-Browser, ebenfalls mit installiertem Zertifikat.

## 12. Zum Schluss prüfen

- [ ] Server neu starten (`sudo reboot`): nach etwa 2 Minuten ist `https://bonflow.lan/admin` wieder da.
- [ ] Ein Handy ist im WLAN, die App meldet sich an, eine Testbestellung wird gedruckt.
- [ ] Der Strom wird kurz getrennt (oder die USV ausgesteckt): alles kommt von selbst wieder hoch.
- [ ] `ls /opt/bonflow/backups` zeigt eine tägliche Datenbanksicherung. Kopiere sie regelmässig auf
      einen USB-Stick (siehe [backup.md](backup.md)).

## 13. Wenn etwas nicht geht

| Problem | Ursache und Abhilfe |
|---|---|
| Handy bekommt keine IP | Hat der Access Point noch einen eigenen DHCP-Server? Ausschalten. `systemctl status dnsmasq` und `sudo journalctl -u dnsmasq -n 50` auf dem Server. |
| `bonflow.lan` nicht gefunden | Das Handy hat nicht den DNS des Servers: WLAN trennen und neu verbinden; auf dem Handy private DNS («Privates DNS») ausschalten; `dig +short @192.168.50.1 bonflow.lan` auf dem Server prüfen. |
| Handys erreichen den Server nicht | Client-Isolation («AP isolation») im Access Point ist an. |
| App: «Dem Zertifikat des Servers wird nicht vertraut» | Die App kennt das Zertifikat noch nicht: den QR-Code im Admin scannen. Enthält der QR-Code kein Zertifikat, fehlt `ca/root.crt` (Schritt 9) oder `BONFLOW_CA_FILE` in der `.env`. |
| Liste «Server im Netzwerk» bleibt leer | Der Access Point filtert Multicast zwischen WLAN und LAN («IGMP-Snooping», «Multicast to Unicast» ausprobieren); mit dem QR-Code geht es trotzdem. `docker compose logs announce` prüfen. |
| Browser: Zertifikatswarnung | Zertifikat nicht (oder nur in einem anderen Browser) installiert, Schritt 10. |
| `502 Bad Gateway` | Der Server startet noch, 10 bis 20 Sekunden warten. `docker compose logs app`. |
| Zeitfehler, Anmeldungen laufen ab | Die Uhr des Servers geht falsch. `chrony` stellt sie ohne Internet nicht. Kontrolliere Uhrzeit und BIOS-Batterie; bei Bedarf `sudo timedatectl set-time "2026-12-01 12:00:00"`. |
| `docker compose cp ... root.crt` findet nichts | Caddy hat noch keine CA erzeugt: einmal `https://bonflow.lan` aufrufen oder 30 Sekunden warten, dann wiederholen. |

## 14. Updates

Updates brauchen kurzzeitig Internet. Am einfachsten ist ein **USB-Netzwerkadapter** am Server, den du nur
für Updates per Kabel mit einem normalen Router verbindest. Einmalig einrichten: Name des Adapters mit
`ip -br link` herausfinden (z. B. `enx00e04c680001`) und in `/etc/netplan/01-bonflow.yaml` unter
`ethernets:` ergänzen:

```yaml
    enx00e04c680001:
      dhcp4: true
      dhcp4-overrides:
        use-dns: false      # der Name bonflow.lan bleibt beim eigenen DNS
      optional: true        # der Server startet auch, wenn der Adapter nirgends angeschlossen ist
```

`sudo netplan apply`. Für ein Update den Adapter mit dem Router verbinden und dann:

```bash
cd /opt/bonflow
git pull
docker compose --profile web --profile discovery pull
docker compose --profile discovery build announce
docker compose up -d
```

Danach das Kabel wieder abziehen. Die Datenbank wird beim Start automatisch migriert. Mach vorher eine
Sicherung (`ls backups`, siehe [backup.md](backup.md)). Wer eine bestimmte Version will, setzt
`BONFLOW_VERSION=x.y.z` (Server) bzw. `BONFLOW_WEBAPP_VERSION=x.y.z` (Web-App) in der `.env`.
