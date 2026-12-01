package ch.bonflow.discovery;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * What the apps need to connect to this server.
 *
 * @param caFile root certificate (PEM) the proxy signs with when it uses its own CA (Caddy
 *               {@code tls internal}); the QR code of the admin hands it to the app so that nothing has
 *               to be installed on the phones. Empty: the server uses a certificate every device trusts.
 */
@ConfigurationProperties("bonflow.connect")
public record ConnectProperties(@DefaultValue("") String caFile) {
}
