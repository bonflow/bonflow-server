package ch.bonflow.masterdata;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Venue wide settings that are changed in the admin UI and travel to the app with the master data. */
@Service
public class SettingsService {

    static final String COURSES_ENABLED = "courses.enabled";
    static final String FOLLOW_UP_ENABLED = "orders.follow-up.enabled";
    static final String COMPLETION_ENABLED = "orders.completion.enabled";

    static final String PAYMENT_ENABLED = "orders.payment.enabled";
    static final String CATEGORY_FOLDERS_ENABLED = "menu.category-folders.enabled";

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

    /**
     * Whether the app shows the article categories as folders (tap a category to see its subcategories and
     * articles). Off by default: the app shows all categories on one page.
     */
    @Transactional(readOnly = true)
    public boolean categoryFoldersEnabled() {
        return flag(CATEGORY_FOLDERS_ENABLED, false);
    }

    @Transactional
    public void setCategoryFoldersEnabled(boolean enabled) {
        set(CATEGORY_FOLDERS_ENABLED, enabled);
    }

    /**
     * Whether the app asks for the payment before an order is sent. Off by default: payment is then
     * handled completely outside of BonFlow.
     */
    @Transactional(readOnly = true)
    public boolean paymentEnabled() {
        return flag(PAYMENT_ENABLED, false);
    }

    @Transactional
    public void setPaymentEnabled(boolean enabled) {
        set(PAYMENT_ENABLED, enabled);
    }

    private boolean flag(String key) {
        return flag(key, true);
    }

    private boolean flag(String key, boolean defaultValue) {
        return settings.findById(key).map(s -> Boolean.parseBoolean(s.getValue())).orElse(defaultValue);
    }

    private void set(String key, boolean enabled) {
        AppSetting setting = settings.findById(key).orElseGet(() -> new AppSetting(key, "true"));
        setting.setValue(Boolean.toString(enabled));
        settings.save(setting);
    }
}
