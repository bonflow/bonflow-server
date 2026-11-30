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
class DemoDataTests {

    @Autowired
    DemoDataService demoData;
    @Autowired
    MasterDataService masterData;
    @Autowired
    PrinterRepository printers;
    @Autowired
    StationRepository stations;

    @Test
    void loadsTablesPrintersStationsCategoriesAndArticles() {
        ImportResult result = demoData.load();

        assertThat(result.counts().get(TransferSection.TABLES).created()).isEqualTo(40);
        MasterDataSnapshot snapshot = masterData.snapshot();
        assertThat(snapshot.tables()).extracting(MasterDataSnapshot.TableDto::label)
                .contains("A1", "A8", "B4", "C8", "D1", "E8");
        assertThat(snapshot.categories()).extracting(MasterDataSnapshot.CategoryDto::name)
                .contains("Getränke", "Essen");
        assertThat(snapshot.articles()).hasSizeGreaterThan(10);

        assertThat(printers.findAll()).extracting(Printer::getName, Printer::getHost)
                .contains(org.assertj.core.groups.Tuple.tuple("Buffet", "10.2.1.99"),
                        org.assertj.core.groups.Tuple.tuple("Küche", "10.2.1.98"));
        assertThat(stations.findAll()).extracting(Station::getName).contains("Buffet", "Küche");

        assertThat(snapshot.paymentMethods()).extracting(MasterDataSnapshot.PaymentMethodDto::name,
                MasterDataSnapshot.PaymentMethodDto::cash)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Bar", true),
                        org.assertj.core.groups.Tuple.tuple("Twint", false));
    }

    @Test
    void loadingTwiceDoesNotDuplicateAnything() {
        demoData.load();
        int tables = masterData.snapshot().tables().size();
        long printerCount = printers.count();

        ImportResult second = demoData.load();

        second.counts().values().forEach(c -> assertThat(c.created()).isZero());
        assertThat(masterData.snapshot().tables()).hasSize(tables);
        assertThat(printers.count()).isEqualTo(printerCount);
    }
}
