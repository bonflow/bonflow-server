package ch.bonflow.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DiscoveryAnnouncerTests {

    @Test
    void txtRecordCarriesNameApiPathAndTheConfiguredAddress() {
        var txt = DiscoveryAnnouncer.txtRecord(new DiscoveryProperties(true, "Rössli", " https://bonflow.lan ", 0));

        assertThat(txt).containsEntry("name", "Rössli").containsEntry("url", "https://bonflow.lan")
                .containsEntry("api", "/api/v1");
    }

    @Test
    void withoutAnAddressTheAppUsesWhatItFound() {
        var txt = DiscoveryAnnouncer.txtRecord(new DiscoveryProperties(true, "BonFlow", "", 0));

        assertThat(txt).doesNotContainKey("url");
    }

    @Test
    void portComesFromTheSettingThenTheAddressThenTheServer() {
        assertThat(DiscoveryAnnouncer.port(new DiscoveryProperties(true, "x", "https://a.lan", 8443), 8080))
                .isEqualTo(8443);
        assertThat(DiscoveryAnnouncer.port(new DiscoveryProperties(true, "x", "https://a.lan", 0), 8080))
                .isEqualTo(443);
        assertThat(DiscoveryAnnouncer.port(new DiscoveryProperties(true, "x", "http://a.lan", 0), 8080)).isEqualTo(80);
        assertThat(DiscoveryAnnouncer.port(new DiscoveryProperties(true, "x", "http://a.lan:9000", 0), 8080))
                .isEqualTo(9000);
        assertThat(DiscoveryAnnouncer.port(new DiscoveryProperties(true, "x", "", 0), 8080)).isEqualTo(8080);
    }
}
