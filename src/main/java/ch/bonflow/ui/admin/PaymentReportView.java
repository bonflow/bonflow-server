package ch.bonflow.ui.admin;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import ch.bonflow.ordering.OrderService;
import ch.bonflow.ordering.PaymentReport;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.RolesAllowed;

/** Cash-up: what was paid in a period, per payment method and payment by payment. */
@Route(value = "admin/payments", layout = AdminLayout.class)
@PageTitle("Abrechnung | BonFlow Admin")
@RolesAllowed({"ADMIN", "MANAGER"})
public class PaymentReportView extends VerticalLayout {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");

    private final OrderService orders;
    private final DatePicker from = new DatePicker("Von");
    private final DatePicker to = new DatePicker("Bis (inkl.)");
    private final Grid<PaymentReport.MethodTotal> summary = new Grid<>();
    private final Grid<PaymentReport.Line> lines = new Grid<>();
    private final H3 total = new H3();

    public PaymentReportView(OrderService orders) {
        this.orders = orders;
        setSizeFull();
        from.setValue(LocalDate.now());
        to.setValue(LocalDate.now());
        Button show = new Button("Anzeigen", VaadinIcon.SEARCH.create(), e -> refresh());
        show.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        HorizontalLayout filters = new HorizontalLayout(from, to, show);
        filters.setDefaultVerticalComponentAlignment(Alignment.END);

        summary.addColumn(PaymentReport.MethodTotal::methodName).setHeader("Zahlmittel");
        summary.addColumn(PaymentReport.MethodTotal::count).setHeader("Zahlungen");
        summary.addColumn(m -> money(m.amount())).setHeader("Betrag");
        summary.setAllRowsVisible(true);

        lines.addColumn(l -> TIME.format(l.paidAt().atZone(ZoneId.systemDefault()))).setHeader("Zeit");
        lines.addColumn(PaymentReport.Line::tableLabel).setHeader("Tisch");
        lines.addColumn(PaymentReport.Line::waiterName).setHeader("Bedienung");
        lines.addColumn(PaymentReport.Line::methodName).setHeader("Zahlmittel");
        lines.addColumn(l -> money(l.amount())).setHeader("Betrag");
        lines.addColumn(l -> l.tendered() == null ? "" : money(l.tendered())).setHeader("Erhalten");
        lines.addColumn(l -> l.change() == null ? "" : money(l.change())).setHeader("Rückgeld");
        lines.setSizeFull();

        add(new H2("Abrechnung"), filters, total, summary, lines,
                new Paragraph("Beträge sind die bestellten Beträge (Preis mal Menge); stornierte Positionen "
                        + "werden nicht abgezogen."));
        refresh();
    }

    private void refresh() {
        if (from.getValue() == null || to.getValue() == null) {
            return;
        }
        ZoneId zone = ZoneId.systemDefault();
        PaymentReport report = orders.paymentReport(from.getValue().atStartOfDay(zone).toInstant(),
                to.getValue().plusDays(1).atStartOfDay(zone).toInstant());
        total.setText("Total: " + money(report.total()) + " (" + report.count() + " Zahlungen)");
        summary.setItems(report.methods());
        lines.setItems(report.lines());
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
