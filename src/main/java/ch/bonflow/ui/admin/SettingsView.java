package ch.bonflow.ui.admin;

import ch.bonflow.masterdata.SettingsService;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.RolesAllowed;

/** Venue wide settings. Changes reach the apps with the next master data refresh. */
@Route(value = "admin/settings", layout = AdminLayout.class)
@PageTitle("Einstellungen | BonFlow Admin")
@RolesAllowed({"ADMIN", "MANAGER"})
public class SettingsView extends VerticalLayout {

    public SettingsView(SettingsService settings) {
        Checkbox courses = new Checkbox("Gänge bei Bestellungen verwenden");
        courses.setHelperText("Ausgeschaltet verschwindet die Gang-Auswahl in der App und im Bestelldialog.");
        courses.setValue(settings.coursesEnabled());
        Checkbox followUp = new Checkbox("Nachbestellungen erlauben");
        followUp.setHelperText("Ausgeschaltet ist jede Bestellung eine neue Bestellung; die Nachbestell-Auswahl entfällt.");
        followUp.setValue(settings.followUpEnabled());
        Checkbox completion = new Checkbox("Bestellungen manuell abschliessen");
        completion.setHelperText("Ausgeschaltet entfällt \"Abschliessen\" in der App: Eine Bestellung gilt als "
                + "abgeschlossen, sobald alle Stationen sie fertig gemeldet haben.");
        completion.setValue(settings.completionEnabled());
        Checkbox folders = new Checkbox("Kategorien als Ordner anzeigen");
        folders.setHelperText("Eingeschaltet zeigt die App zuerst die Kategorien als Ordner; ein Tipp öffnet die "
                + "Unterkategorien und Artikel. Übersichtlicher bei vielen Artikeln.");
        folders.setValue(settings.categoryFoldersEnabled());
        Checkbox payment = new Checkbox("Beim Senden abrechnen");
        payment.setHelperText("Eingeschaltet zeigt die App vor dem Senden den Gesamtbetrag und die Zahlmittel "
                + "(unter \"Zahlmittel\" verwaltet). Bar rechnet das Rückgeld aus.");
        payment.setValue(settings.paymentEnabled());
        Button save = new Button("Speichern", e -> {
            settings.setCoursesEnabled(courses.getValue());
            settings.setFollowUpEnabled(followUp.getValue());
            settings.setCompletionEnabled(completion.getValue());
            settings.setPaymentEnabled(payment.getValue());
            settings.setCategoryFoldersEnabled(folders.getValue());
            Notification.show("Einstellungen gespeichert.", 3000, Notification.Position.BOTTOM_END);
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        add(new H2("Einstellungen"), courses, followUp, completion, payment, folders, save);
    }
}
