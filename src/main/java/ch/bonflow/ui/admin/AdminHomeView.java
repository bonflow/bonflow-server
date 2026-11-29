package ch.bonflow.ui.admin;

import java.util.List;

import ch.bonflow.masterdata.DemoDataService;
import ch.bonflow.masterdata.InvalidTransferException;
import ch.bonflow.masterdata.MasterDataTransferService;
import ch.bonflow.masterdata.TransferSection;
import ch.bonflow.printing.PrintAdminService;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouterLink;
import jakarta.annotation.security.RolesAllowed;

/** Entry point of the admin UI. CRUD views (tables, articles, stations, users) hang off this. */
@Route(value = "admin", layout = AdminLayout.class)
@PageTitle("Admin | BonFlow")
@RolesAllowed({"ADMIN", "MANAGER"})
public class AdminHomeView extends VerticalLayout {

    public AdminHomeView(PrintAdminService printAdmin, MasterDataTransferService transfer, DemoDataService demoData) {
        add(new H1("BonFlow Admin"), new Paragraph("Stammdaten verwalten: Bereiche, Tische, Drucker, Stationen, Kategorien, Artikel und Modifier."));
        add(new Button("Stammdaten importieren / exportieren", VaadinIcon.EXCHANGE.create(),
                e -> new TransferDialog(transfer, List.of(TransferSection.values()), () -> { }).open()));
        Button demo = new Button("Demodaten laden", VaadinIcon.MAGIC.create(), e -> {
            ConfirmDialog dialog = new ConfirmDialog();
            dialog.setHeader("Demodaten laden");
            dialog.setText("Legt Beispieldaten an: 5 Bereiche mit den Tischen A1-A8 bis E1-E8, die Drucker Buffet "
                    + "(10.2.1.99) und Küche (10.2.1.98), je eine Station, die Kategorien Getränke und Essen sowie "
                    + "einige Artikel. Vorhandene Einträge mit gleichem Namen werden aktualisiert, nichts wird "
                    + "gelöscht.");
            dialog.setCancelable(true);
            dialog.setConfirmText("Laden");
            dialog.addConfirmListener(c -> {
                try {
                    demoData.load();
                    Notification.show("Demodaten geladen.", 5000, Notification.Position.MIDDLE)
                            .addThemeVariants(NotificationVariant.SUCCESS);
                } catch (InvalidTransferException ex) {
                    Notification.show("Demodaten konnten nicht geladen werden: " + ex.getMessage(), 8000,
                            Notification.Position.MIDDLE).addThemeVariants(NotificationVariant.ERROR);
                }
            });
            dialog.open();
        });
        add(demo);
        if (printAdmin.anyPrinterOffline()) {
            Div warning = new Div(new Span("⚠ Mindestens ein Drucker ist nicht erreichbar. "),
                    new RouterLink("Druck-Status ansehen", PrintStatusView.class));
            warning.getStyle().set("border", "2px solid var(--lumo-error-color)")
                    .set("color", "var(--lumo-error-text-color)").set("padding", "var(--lumo-space-m)")
                    .set("border-radius", "var(--lumo-border-radius-m)");
            add(warning);
        }
    }
}
