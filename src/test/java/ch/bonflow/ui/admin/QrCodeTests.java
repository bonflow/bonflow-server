package ch.bonflow.ui.admin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QrCodeTests {

    @Test
    void drawsAnSvgWithModulesAndIsStable() {
        String svg = QrCode.svg("https://bonflow.lan");

        assertThat(svg).startsWith("<svg").contains("viewBox=\"0 0 ").contains("<path d=\"M").endsWith("</svg>");
        assertThat(QrCode.svg("https://bonflow.lan")).isEqualTo(svg);
        assertThat(QrCode.svg("https://other.lan")).isNotEqualTo(svg);
    }
}
