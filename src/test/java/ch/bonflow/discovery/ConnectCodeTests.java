package ch.bonflow.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConnectCodeTests {

    @Test
    void withoutACertificateTheCodeIsJustTheAddress() {
        assertThat(ConnectCode.payload("https://bonflow.lan", Optional.empty())).isEqualTo("https://bonflow.lan");
    }

    @Test
    void withACertificateTheCodeIsASmallJsonObject() {
        assertThat(ConnectCode.payload("https://bonflow.lan", Optional.of("MIIB+/=="))).isEqualTo(
                "{\"url\":\"https://bonflow.lan\",\"ca\":\"MIIB+/==\"}");
    }

    @Test
    void thePemIsReducedToItsBase64Body(@TempDir Path dir) throws Exception {
        Path pem = dir.resolve("root.crt");
        Files.writeString(pem, "-----BEGIN CERTIFICATE-----\nMIIB\nabcd==\n-----END CERTIFICATE-----\n");

        assertThat(ConnectCode.readCa(pem.toString())).contains("MIIBabcd==");
        assertThat(ConnectCode.readCa(dir.resolve("missing.crt").toString())).isEmpty();
        assertThat(ConnectCode.readCa("")).isEmpty();
    }
}
