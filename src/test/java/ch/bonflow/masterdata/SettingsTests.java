package ch.bonflow.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import ch.bonflow.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "bonflow.security.jwt-secret=test-secret-test-secret-test-secret-0123")
@Import(TestcontainersConfiguration.class)
@Transactional
class SettingsTests {

    @Autowired
    SettingsService settings;
    @Autowired
    MasterDataService masterData;

    @Test
    void coursesAreEnabledByDefaultAndTheSwitchReachesTheApp() {
        assertThat(settings.coursesEnabled()).isTrue();
        assertThat(masterData.snapshot().settings().coursesEnabled()).isTrue();

        settings.setCoursesEnabled(false);

        assertThat(settings.coursesEnabled()).isFalse();
        assertThat(masterData.snapshot().settings().coursesEnabled()).isFalse();

        settings.setCoursesEnabled(true);
        assertThat(masterData.snapshot().settings().coursesEnabled()).isTrue();
    }

    @Test
    void orderSwitchesAreOnByDefaultAndReachTheApp() {
        assertThat(masterData.snapshot().settings().followUpEnabled()).isTrue();
        assertThat(masterData.snapshot().settings().completionEnabled()).isTrue();

        settings.setFollowUpEnabled(false);
        settings.setCompletionEnabled(false);

        assertThat(masterData.snapshot().settings().followUpEnabled()).isFalse();
        assertThat(masterData.snapshot().settings().completionEnabled()).isFalse();
    }

    @Test
    void paymentIsOffByDefaultAndReachesTheApp() {
        assertThat(masterData.snapshot().settings().paymentEnabled()).isFalse();
        assertThat(masterData.snapshot().paymentMethods()).extracting(MasterDataSnapshot.PaymentMethodDto::name)
                .contains("Bar");

        settings.setPaymentEnabled(true);

        assertThat(masterData.snapshot().settings().paymentEnabled()).isTrue();
    }

    @Test
    void categoryFoldersAreOffByDefaultAndReachTheApp() {
        assertThat(masterData.snapshot().settings().categoryFoldersEnabled()).isFalse();

        settings.setCategoryFoldersEnabled(true);

        assertThat(settings.categoryFoldersEnabled()).isTrue();
        assertThat(masterData.snapshot().settings().categoryFoldersEnabled()).isTrue();
    }
}
