package ch.bonflow.discovery;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Announcing the server in the local network (mDNS / DNS-SD, service type {@code _bonflow._tcp}).
 *
 * @param enabled announce at all; off by default because a container in a Docker network cannot reach
 *                the LAN with multicast (see docs/discovery.md)
 * @param name    name shown in the list of the app, e.g. the name of the venue
 * @param url     address the app should use (e.g. {@code https://bonflow.lan}); if empty the app uses
 *                the IP address and port it found the server at
 * @param port    port to announce; defaults to the port of the URL, else the port of the server
 */
@ConfigurationProperties("bonflow.discovery")
public record DiscoveryProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("BonFlow") String name,
        @DefaultValue("") String url,
        @DefaultValue("0") int port) {
}
