package ch.bonflow.ui.admin;

import java.util.Optional;

import ch.bonflow.discovery.ConnectCode;
import ch.bonflow.discovery.ConnectProperties;
import ch.bonflow.discovery.DiscoveryProperties;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.RolesAllowed;

/**
 * The address the apps connect to as a QR code: scanned in the app on the first start instead of typing
 * the address. Prefilled with the address this page was opened at (behind the proxy that is the address
 * of the venue), can be changed.
 */
@Route(value = "admin/connect", layout = AdminLayout.class)
@PageTitle("App verbinden | BonFlow Admin")
@RolesAllowed({"ADMIN", "MANAGER"})
public class ConnectView extends VerticalLayout {

    private final TextField address = new TextField("Adresse des Servers");
    private final Div code = new Div();
    private final Optional<String> ca;

    public ConnectView(DiscoveryProperties discovery, ConnectProperties connect) {
        this.ca = ConnectCode.readCa(connect.caFile());
        address.setWidth("24rem");
        address.setValueChangeMode(ValueChangeMode.LAZY);
        address.addValueChangeListener(e -> render());
        code.setWidth("22rem");
        code.setHeight("22rem");
        code.getStyle().set("background", "white").set("border", "1px solid var(--lumo-contrast-20pct)");
        add(new H2("App verbinden"),
                new Paragraph("In der App beim ersten Start «QR-Code scannen» wählen und diesen Code scannen. "
                        + "Im selben WLAN findet die App den Server auch in der Liste «Server im Netzwerk», "
                        + "wenn die Ankündigung im Netzwerk eingeschaltet ist (siehe docs/discovery.md)."),
                address, code,
                certificateInfo(connect),
                new Paragraph(discovery.enabled()
                        ? "Ankündigung im Netzwerk: eingeschaltet als «" + discovery.name() + "»."
                        : "Ankündigung im Netzwerk: ausgeschaltet."));
        if (!discovery.url().isBlank()) {
            address.setValue(discovery.url().strip());
        } else {
            UI.getCurrent().getPage().fetchCurrentURL(url -> {
                int port = url.getPort();
                address.setValue(url.getProtocol() + "://" + url.getHost() + (port > 0 ? ":" + port : ""));
            });
        }
        render();
    }

    private Div certificateInfo(ConnectProperties connect) {
        Div info = new Div();
        if (connect.caFile().isBlank()) {
            return info;
        }
        if (ca.isEmpty()) {
            info.setText("Das Zertifikat des Servers (BONFLOW_CA_FILE) konnte nicht gelesen werden. Der QR-Code "
                    + "enthält nur die Adresse.");
            return info;
        }
        info.add(new Paragraph("Der QR-Code enthält auch das Zertifikat des Servers: die App vertraut damit diesem "
                + "Server, auf dem Handy muss nichts installiert werden. Browser und Tablets brauchen das "
                + "Zertifikat einmalig im Betriebssystem:"),
                new Anchor("/ca.crt", "Zertifikat herunterladen (bonflow-root.crt)"));
        return info;
    }

    private void render() {
        String value = address.getValue() == null ? "" : address.getValue().strip();
        if (value.isEmpty()) {
            code.getElement().setProperty("innerHTML", "");
            return;
        }
        code.getElement().setProperty("innerHTML", QrCode.svg(ConnectCode.payload(value, ca)));
    }
}
