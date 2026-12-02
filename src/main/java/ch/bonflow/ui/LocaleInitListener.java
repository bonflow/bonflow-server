package ch.bonflow.ui;

import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinServiceInitListener;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Sets the Swiss German locale on every UI, so that date pickers and other locale aware components show dates as
 * {@code 23.12.2026} instead of the browser's default (for example {@code 12/23/2026}).
 */
@Component
class LocaleInitListener implements VaadinServiceInitListener {

    static final Locale LOCALE = Locale.forLanguageTag("de-CH");

    @Override
    public void serviceInit(ServiceInitEvent event) {
        event.getSource().addUIInitListener(ui -> ui.getUI().setLocale(LOCALE));
    }
}
