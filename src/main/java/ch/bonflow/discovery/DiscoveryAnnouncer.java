package ch.bonflow.discovery;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.annotation.PreDestroy;
import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Registers the server as {@code _bonflow._tcp} in the local network once it is up. A failure (no network,
 * multicast blocked) is only logged: the app can still be pointed to the server by hand or by QR code.
 */
@Component
@ConditionalOnProperty(name = "bonflow.discovery.enabled", havingValue = "true")
class DiscoveryAnnouncer {

    static final String SERVICE_TYPE = "_bonflow._tcp.local.";
    private static final Logger log = LoggerFactory.getLogger(DiscoveryAnnouncer.class);

    private final DiscoveryProperties properties;
    private final int serverPort;
    private JmDNS jmdns;

    DiscoveryAnnouncer(DiscoveryProperties properties, @Value("${server.port:8080}") int serverPort) {
        this.properties = properties;
        this.serverPort = serverPort;
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        try {
            InetAddress address = lanAddress();
            jmdns = JmDNS.create(address);
            jmdns.registerService(ServiceInfo.create(SERVICE_TYPE, properties.name(), port(properties, serverPort), 0,
                    0, txtRecord(properties)));
            log.info("Announcing '{}' as {} on {}", properties.name(), SERVICE_TYPE, address.getHostAddress());
        } catch (IOException | RuntimeException e) {
            log.warn("Could not announce the server in the network: {}", e.toString());
        }
    }

    @PreDestroy
    void close() throws IOException {
        if (jmdns != null) {
            jmdns.close();
        }
    }

    /** Key/value pairs the app reads: display name, address to use, API path. */
    static Map<String, String> txtRecord(DiscoveryProperties properties) {
        Map<String, String> txt = new LinkedHashMap<>();
        txt.put("name", properties.name());
        if (!properties.url().isBlank()) {
            txt.put("url", properties.url().strip());
        }
        txt.put("api", "/api/v1");
        return txt;
    }

    static int port(DiscoveryProperties properties, int serverPort) {
        if (properties.port() > 0) {
            return properties.port();
        }
        if (!properties.url().isBlank()) {
            URI uri = URI.create(properties.url().strip());
            if (uri.getPort() > 0) {
                return uri.getPort();
            }
            if ("https".equalsIgnoreCase(uri.getScheme())) {
                return 443;
            }
            if ("http".equalsIgnoreCase(uri.getScheme())) {
                return 80;
            }
        }
        return serverPort;
    }

    /** First IPv4 address of an interface that is up, not a loopback or virtual one. */
    private static InetAddress lanAddress() throws IOException {
        for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!nic.isUp() || nic.isLoopback() || nic.isVirtual() || !nic.supportsMulticast()) {
                continue;
            }
            for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                    return address;
                }
            }
        }
        return InetAddress.getLocalHost();
    }
}
