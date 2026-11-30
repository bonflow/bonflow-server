"""Announces BonFlow in the LAN as _bonflow._tcp (mDNS), for Docker installations.

Runs in the host network of the Docker host (multicast does not leave a Docker network). Settings from the
environment: BONFLOW_DISCOVERY_NAME, BONFLOW_PUBLIC_URL (e.g. https://bonflow.lan).
"""
import os
import signal
import socket
import threading
from urllib.parse import urlparse

from zeroconf import ServiceInfo, Zeroconf

name = os.environ.get("BONFLOW_DISCOVERY_NAME", "BonFlow")
url = os.environ.get("BONFLOW_PUBLIC_URL", "").strip()
parsed = urlparse(url) if url else None
port = (parsed.port or (443 if parsed.scheme == "https" else 80)) if parsed and parsed.hostname else 443


def lan_address():
    """The IPv4 address of the interface that leads to the LAN (no packet is sent)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("192.0.2.1", 9))
        return s.getsockname()[0]
    finally:
        s.close()


properties = {"name": name, "api": "/api/v1"}
if url:
    properties["url"] = url
address = lan_address()
info = ServiceInfo(
    "_bonflow._tcp.local.",
    f"{name}._bonflow._tcp.local.",
    addresses=[socket.inet_aton(address)],
    port=port,
    properties=properties,
    server=f"{socket.gethostname()}.local.",
)
zeroconf = Zeroconf()
zeroconf.register_service(info)
print(f"Announcing '{name}' on {address}:{port} {properties}", flush=True)

stop = threading.Event()
for sig in (signal.SIGINT, signal.SIGTERM):
    signal.signal(sig, lambda *_: stop.set())
stop.wait()
zeroconf.unregister_service(info)
zeroconf.close()
