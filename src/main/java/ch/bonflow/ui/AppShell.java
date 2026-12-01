package ch.bonflow.ui;

import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.Push;
import com.vaadin.flow.server.AppShellSettings;
import com.vaadin.flow.theme.aura.Aura;

/**
 * Vaadin app shell. {@code @Push} enables WebSocket push, which the station displays
 * rely on for live ticket updates (docs/architecture.md section 6).
 *
 * <p>Once an app shell exists, Vaadin no longer loads a theme by itself, so the Aura theme is
 * loaded explicitly, followed by our colours in {@code META-INF/resources/styles.css}.
 */
@Push
@StyleSheet(Aura.STYLESHEET)
@StyleSheet("styles.css")
public class AppShell implements AppShellConfigurator {

    /** Icon of the admin UI in the browser tab (the same mark as bonflow.ch). */
    @Override
    public void configurePage(AppShellSettings settings) {
        settings.addFavIcon("icon", "icons/favicon.svg", "any");
        settings.addFavIcon("icon", "icons/favicon-32.png", "32x32");
        settings.addFavIcon("apple-touch-icon", "icons/apple-touch-icon.png", "180x180");
    }
}
