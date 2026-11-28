package ch.bonflow.masterdata;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Venue wide settings that are changed in the admin UI and travel to the app with the master data. */
@Service
public class SettingsService {

    static final String COURSES_ENABLED = "courses.enabled";
    static final String FOLLOW_UP_ENABLED = "orders.follow-up.enabled";
    static final String COMPLETION_ENABLED = "orders.completion.enabled";

    private final AppSettingRepository settings;

    SettingsService(AppSettingRepository settings) {
        this.settings = settings;
    }

    /** Whether orders can assign articles to courses ("Gang"). On by default. */
    @Transactional(readOnly = true)
    public boolean coursesEnabled() {
        return flag(COURSES_ENABLED);
    }

    @Transactional
    public void setCoursesEnabled(boolean enabled) {
        set(COURSES_ENABLED, enabled);
    }

    /**
     * Whether items can be added to an existing order ("Nachbestellung"). On by default; when off,
     * every submission is a new order.
     */
    @Transactional(readOnly = true)
    public boolean followUpEnabled() {
        return flag(FOLLOW_UP_ENABLED);
    }

    @Transactional
    public void setFollowUpEnabled(boolean enabled) {
        set(FOLLOW_UP_ENABLED, enabled);
    }

    /**
     * Whether waiters complete orders by hand ("Abschliessen"). On by default; when off, an order is
     * completed automatically as soon as all its stations are done.
     */
    @Transactional(readOnly = true)
    public boolean completionEnabled() {
        return flag(COMPLETION_ENABLED);
    }

    @Transactional
    public void setCompletionEnabled(boolean enabled) {
        set(COMPLETION_ENABLED, enabled);
    }

    private boolean flag(String key) {
        return settings.findById(key).map(s -> Boolean.parseBoolean(s.getValue())).orElse(true);
    }

    private void set(String key, boolean enabled) {
        AppSetting setting = settings.findById(key).orElseGet(() -> new AppSetting(key, "true"));
        setting.setValue(Boolean.toString(enabled));
        settings.save(setting);
    }
}
