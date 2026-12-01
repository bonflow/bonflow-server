package ch.bonflow.ui.admin;

import java.util.ArrayList;
import java.util.List;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.component.applayout.DrawerToggle;
import ch.bonflow.users.AdminUserService;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.sidenav.SideNav;
import com.vaadin.flow.component.sidenav.SideNavItem;
import com.vaadin.flow.spring.security.AuthenticationContext;
import jakarta.annotation.security.RolesAllowed;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Navigation shell of the admin UI. Vaadin also checks the access rules of the parent layout, so it
 * needs its own annotation; the individual views narrow it down (e.g. accounts: ADMIN only).
 */
@RolesAllowed({"ADMIN", "MANAGER"})
public class AdminLayout extends AppLayout implements AfterNavigationObserver {

    private record Entry(String label, Class<? extends Component> view, VaadinIcon icon) {
    }

    private record Group(SideNavItem item, List<Class<? extends Component>> views) {
    }

    private final List<Group> groups = new ArrayList<>();

    private final AdminUserService accounts;

    public AdminLayout(AdminUserService accounts, AuthenticationContext authentication,
            ObjectProvider<BuildProperties> build) {
        this.accounts = accounts;
        Image logo = new Image("icons/favicon.svg", "BonFlow");
        logo.setHeight("2rem");
        logo.getStyle().set("margin-left", "0.25rem");
        H1 title = new H1("BonFlow Admin");
        title.getStyle().set("font-size", "1.25rem").set("margin", "0");

        var auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth == null ? "" : auth.getName();
        Span user = new Span(username);
        Button password = new Button("Passwort ändern", e -> openPasswordDialog(username));
        password.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        Button logout = new Button("Abmelden", e -> authentication.logout());
        logout.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        HorizontalLayout account = new HorizontalLayout(user, password, logout);
        account.setAlignItems(FlexComponent.Alignment.CENTER);
        account.getStyle().set("margin-left", "auto").set("padding-right", "1rem");
        addToNavbar(new DrawerToggle(), logo, title, account);

        SideNav nav = new SideNav();
        nav.addItem(new SideNavItem("Start", AdminHomeView.class, VaadinIcon.HOME.create()));
        nav.addItem(
                group("Tagesgeschäft", VaadinIcon.CLOCK,
                        entry("Bestellungen", OrdersView.class, VaadinIcon.LIST),
                        entry("Abrechnung", PaymentReportView.class, VaadinIcon.MONEY),
                        entry("Druck-Status", PrintStatusView.class, VaadinIcon.PRINT)),
                group("Karte", VaadinIcon.CART,
                        entry("Artikel", ArticlesView.class, VaadinIcon.CART),
                        entry("Kategorien", CategoriesView.class, VaadinIcon.TAGS),
                        entry("Modifier", ModifierGroupsView.class, VaadinIcon.OPTIONS),
                        entry("Karte in der App", MenuLayoutView.class, VaadinIcon.GRID_BIG)),
                group("Lokal", VaadinIcon.TABLE,
                        entry("Bereiche", AreasView.class, VaadinIcon.LAYOUT),
                        entry("Tische", TablesView.class, VaadinIcon.TABLE)),
                group("Küche und Bar", VaadinIcon.PRINT,
                        entry("Drucker", PrintersView.class, VaadinIcon.PRINT),
                        entry("Stationen", StationsView.class, VaadinIcon.COG)),
                group("Personal", VaadinIcon.USERS,
                        entry("Mitarbeitende", WaitersView.class, VaadinIcon.USERS),
                        entry("Konten", AccountsView.class, VaadinIcon.KEY)),
                group("System", VaadinIcon.SLIDERS,
                        entry("Einstellungen", SettingsView.class, VaadinIcon.SLIDERS),
                        entry("Zahlmittel", PaymentMethodsView.class, VaadinIcon.WALLET),
                        entry("App verbinden", ConnectView.class, VaadinIcon.QRCODE)));

        // Build info only exists in a Maven build; a plain IDE run shows "dev".
        BuildProperties props = build.getIfAvailable();
        String version = props == null ? "dev" : props.getVersion();
        Span name = new Span("BonFlow");
        name.getStyle().set("font-weight", "600");
        Span versionLabel = new Span("Version " + version);
        versionLabel.getStyle().set("font-size", "0.8rem").set("opacity", "0.65");
        Div footer = new Div(name, versionLabel,
                link("GitHub", "https://github.com/bonflow/bonflow-server", VaadinIcon.CODE),
                link("bonflow.ch", "https://bonflow.ch", VaadinIcon.EXTERNAL_LINK));
        footer.getStyle().set("display", "flex").set("flex-direction", "column").set("gap", "0.3rem")
                .set("font-size", "0.9rem").set("padding", "1rem")
                .set("border-top", "1px solid var(--vaadin-border-color-secondary, rgba(128,128,128,0.3))");
        VerticalLayout drawer = new VerticalLayout(nav, footer);
        drawer.setPadding(false);
        drawer.setSpacing(false);
        drawer.setHeightFull();
        drawer.setFlexGrow(1, nav);
        addToDrawer(drawer);
    }

    private static Entry entry(String label, Class<? extends Component> view, VaadinIcon icon) {
        return new Entry(label, view, icon);
    }

    /** A folder of the navigation: collapsed until one of its pages is open. */
    private SideNavItem group(String label, VaadinIcon icon, Entry... entries) {
        SideNavItem folder = new SideNavItem(label);
        folder.setPrefixComponent(icon.create());
        List<Class<? extends Component>> views = new ArrayList<>();
        for (Entry e : entries) {
            folder.addItem(new SideNavItem(e.label(), e.view(), e.icon().create()));
            views.add(e.view());
        }
        groups.add(new Group(folder, views));
        return folder;
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        List<HasElement> chain = UI.getCurrent().getInternals().getActiveRouterTargetsChain();
        if (chain.isEmpty()) {
            return;
        }
        Class<?> view = chain.get(0).getClass();
        for (Group g : groups) {
            if (g.views().contains(view)) {
                g.item().setExpanded(true);
            }
        }
    }

    private static Anchor link(String text, String href, VaadinIcon icon) {
        var symbol = icon.create();
        symbol.setSize("1em");
        Anchor a = new Anchor(href, symbol, new Span(text));
        a.setTarget("_blank");
        a.getElement().setAttribute("rel", "noopener noreferrer");
        a.getStyle().set("display", "inline-flex").set("align-items", "center").set("gap", "0.5rem")
                .set("text-decoration", "none");
        return a;
    }

    private void openPasswordDialog(String username) {
        PasswordField current = new PasswordField("Aktuelles Passwort");
        PasswordField next = new PasswordField("Neues Passwort (mind. 8 Zeichen)");
        PasswordField repeat = new PasswordField("Neues Passwort wiederholen");
        for (PasswordField field : new PasswordField[] {current, next, repeat}) {
            field.setWidthFull();
            // The eye button would take a tab stop; Tab should go straight to the next field.
            field.setRevealButtonVisible(false);
        }
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle("Passwort ändern");
        dialog.setWidth("24rem");
        dialog.setMaxWidth("100%");
        VerticalLayout form = new VerticalLayout(current, next, repeat);
        form.setPadding(false);
        form.setSpacing(true);
        dialog.add(form);
        Button save = new Button("Speichern", e -> {
            if (!next.getValue().equals(repeat.getValue())) {
                Notification.show("Die neuen Passwörter stimmen nicht überein.", 4000,
                        Notification.Position.MIDDLE);
                return;
            }
            try {
                accounts.changePassword(username, current.getValue(), next.getValue());
            } catch (IllegalArgumentException ex) {
                Notification.show(ex.getMessage(), 5000, Notification.Position.MIDDLE);
                return;
            }
            dialog.close();
            Notification.show("Passwort geändert.", 3000, Notification.Position.BOTTOM_END);
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(new Button("Abbrechen", e -> dialog.close()), save);
        dialog.open();
        current.focus();
    }
}
