package ch.bonflow.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import ch.bonflow.TestcontainersConfiguration;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "bonflow.security.jwt-secret=test-secret-test-secret-test-secret-0123")
@Import(TestcontainersConfiguration.class)
@Transactional
class MenuLayoutTests {

    @Autowired
    MenuLayoutService layouts;
    @Autowired
    MasterDataService masterData;
    @Autowired
    DemoDataService demo;
    @Autowired
    ArticleRepository articles;
    @PersistenceContext
    EntityManager em;

    long cola;
    long beer;
    long coffee;

    @BeforeEach
    void data() {
        demo.load();
        cola = articleId("Cola 3 dl");
        beer = articleId("Bier 3 dl");
        coffee = articleId("Kaffee");
    }

    @Test
    void bothDeviceTypesStartAlphabeticalWithTheirOwnColumns() {
        var snapshot = masterData.snapshot().layouts();

        assertThat(snapshot).extracting(MasterDataSnapshot.LayoutDto::deviceType, MasterDataSnapshot.LayoutDto::mode,
                MasterDataSnapshot.LayoutDto::columns)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("PHONE", "ALPHABETICAL", 3),
                        org.assertj.core.groups.Tuple.tuple("TABLET", "ALPHABETICAL", 6));
        assertThat(snapshot).allSatisfy(l -> assertThat(l.root()).isNull());
    }

    @Test
    void articlesAndFoldersLiveInSlotsWithGaps() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        layouts.placeArticle(root.getId(), 0, cola);
        layouts.placeArticle(root.getId(), 4, beer); // slots 1-3 stay empty
        MenuFolder warm = layouts.createFolder(root.getId(), 2, "Warm", "#e53935");
        layouts.placeArticle(warm.getId(), 1, coffee);
        flush();

        var phone = masterData.snapshot().layouts().get(0);
        assertThat(phone.mode()).isEqualTo("CUSTOM");
        // the last one is the app-only folder with the articles nobody arranged (new row after slot 4)
        assertThat(phone.root().slots()).extracting(MasterDataSnapshot.SlotDto::position)
                .containsExactly(0, 2, 4, 6);
        assertThat(phone.root().slots().get(3).folder().name()).isEqualTo(MenuLayoutService.UNPLACED_FOLDER);
        assertThat(phone.root().slots().get(0).articleId()).isEqualTo(cola);
        assertThat(phone.root().slots().get(1).folder().name()).isEqualTo("Warm");
        assertThat(phone.root().slots().get(1).folder().color()).isEqualTo("#E53935");
        assertThat(phone.root().slots().get(1).folder().slots()).singleElement()
                .satisfies(s -> {
                    assertThat(s.position()).isEqualTo(1);
                    assertThat(s.articleId()).isEqualTo(coffee);
                });
        // the tablet is untouched
        assertThat(masterData.snapshot().layouts().get(1).mode()).isEqualTo("ALPHABETICAL");
    }

    @Test
    void movingIntoFreeSlotsAcrossFoldersAndSwappingOccupiedOnes() {
        layouts.setMode(DeviceType.TABLET, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.TABLET);
        layouts.placeArticle(root.getId(), 0, cola);
        layouts.placeArticle(root.getId(), 1, beer);
        MenuFolder sub = layouts.createFolder(root.getId(), 5, "Sub", null);
        flush();

        long colaSlot = slotAt(root.getId(), 0).getId();
        layouts.moveSlot(colaSlot, sub.getId(), 3); // into the subfolder
        flush();
        assertThat(layouts.slots(sub.getId())).extracting(MenuSlot::getPosition).containsExactly(3);
        assertThat(layouts.slots(root.getId())).extracting(MenuSlot::getPosition).containsExactly(1, 5);

        long beerSlot = slotAt(root.getId(), 1).getId();
        layouts.moveSlot(beerSlot, sub.getId(), 3); // swap with the cola
        flush();
        assertThat(slotAt(sub.getId(), 3).getArticle().getId()).isEqualTo(beer);
        assertThat(slotAt(root.getId(), 1).getArticle().getId()).isEqualTo(cola);
    }

    @Test
    void aFolderCannotMoveIntoItselfAndPlacingOverAFolderIsRejected() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        MenuFolder a = layouts.createFolder(root.getId(), 0, "A", null);
        MenuFolder b = layouts.createFolder(a.getId(), 0, "B", null);
        flush();

        long aSlot = slotAt(root.getId(), 0).getId();
        assertThatThrownBy(() -> layouts.moveSlot(aSlot, b.getId(), 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> layouts.placeArticle(root.getId(), 0, cola))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> layouts.createFolder(root.getId(), 0, "Doppelt", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void removingAFolderSlotRemovesEverythingInsideAndUnplacedArticlesAreListed() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        MenuFolder a = layouts.createFolder(root.getId(), 0, "A", null);
        MenuFolder b = layouts.createFolder(a.getId(), 0, "B", null);
        layouts.placeArticle(b.getId(), 0, cola);
        layouts.placeArticle(root.getId(), 1, beer);
        flush();
        assertThat(layouts.unplacedArticles(DeviceType.PHONE)).extracting(Article::getId)
                .doesNotContain(cola, beer).contains(coffee);

        layouts.removeSlot(slotAt(root.getId(), 0).getId());
        flush();

        assertThat(em.createQuery("select count(f) from MenuFolder f where f.name in ('A', 'B')", Long.class)
                .getSingleResult()).isZero();
        assertThat(layouts.unplacedArticles(DeviceType.PHONE)).extracting(Article::getId).contains(cola)
                .doesNotContain(beer);
    }

    @Test
    void inactiveArticlesDisappearFromTheAppAndColumnsAreValidated() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        layouts.placeArticle(root.getId(), 0, cola);
        layouts.placeArticle(root.getId(), 1, beer);
        articles.findById(cola).orElseThrow().setActive(false);
        flush();

        assertThat(masterData.snapshot().layouts().get(0).root().slots())
                .extracting(MasterDataSnapshot.SlotDto::articleId).filteredOn(java.util.Objects::nonNull)
                .containsExactly(beer);
        layouts.setColumns(DeviceType.PHONE, 4);
        assertThat(layouts.layout(DeviceType.PHONE).getColumns()).isEqualTo(4);
        assertThatThrownBy(() -> layouts.setColumns(DeviceType.PHONE, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> layouts.setColumns(DeviceType.PHONE, 9)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void generatingFromCategoriesCreatesFoldersWithTheirArticles() {
        layouts.setMode(DeviceType.TABLET, LayoutMode.CUSTOM);
        layouts.generateFromCategories(DeviceType.TABLET);
        flush();

        var root = masterData.snapshot().layouts().get(1).root();
        assertThat(root.slots()).extracting(s -> s.folder().name()).containsExactly("Getränke", "Essen");
        var drinks = root.slots().get(0).folder();
        assertThat(drinks.color()).isEqualTo("#0288D1");
        assertThat(drinks.slots()).hasSize(10);
        assertThat(drinks.slots()).allSatisfy(s -> assertThat(s.articleId()).isNotNull());
        // alphabetical inside the folder
        assertThat(drinks.slots().get(0).articleId()).isEqualTo(articleId("Apfelschorle 3 dl"));
        assertThat(layouts.unplacedArticles(DeviceType.TABLET)).isEmpty();

        // generating again replaces instead of duplicating
        layouts.generateFromCategories(DeviceType.TABLET);
        flush();
        assertThat(masterData.snapshot().layouts().get(1).root().slots()).hasSize(2);
    }

    @Test
    void articlesNobodyArrangedAreCollectedInAnAppOnlyFolder() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        layouts.placeArticle(root.getId(), 0, cola);
        flush();

        var snapshotRoot = masterData.snapshot().layouts().get(0).root();

        var unplaced = snapshotRoot.slots().get(1);
        assertThat(unplaced.position()).isEqualTo(3); // start of the next row (3 columns)
        assertThat(unplaced.folder().name()).isEqualTo("Nicht eingeordnet");
        assertThat(unplaced.folder().id()).isNegative();
        assertThat(unplaced.folder().slots()).extracting(MasterDataSnapshot.SlotDto::articleId)
                .doesNotContain(cola).contains(beer, coffee);
        assertThat(unplaced.folder().slots().get(0).articleId()).isEqualTo(articleId("Apfelschorle 3 dl"));
        // nothing is stored for it
        assertThat(layouts.slots(root.getId())).hasSize(1);
    }

    @Test
    void changingTheColumnsKeepsRowsAndColumnsAndMovesTheRest() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE); // 3 columns
        layouts.placeArticle(root.getId(), 0, cola);   // row 0, column 0
        layouts.placeArticle(root.getId(), 4, coffee); // row 1, column 1
        layouts.placeArticle(root.getId(), 5, beer);   // row 1, column 2
        flush();

        layouts.setColumns(DeviceType.PHONE, 2); // column 2 does not exist any more
        flush();
        assertThat(positions(root.getId())).containsEntry(cola, 0).containsEntry(coffee, 3).containsEntry(beer, 4);

        layouts.setColumns(DeviceType.PHONE, 5);
        flush();
        assertThat(positions(root.getId())).containsEntry(cola, 0).containsEntry(coffee, 6).containsEntry(beer, 10);
    }

    @Test
    void rowHeightHasDefaultsPerDeviceAndIsValidated() {
        var snapshot = masterData.snapshot().layouts();
        assertThat(snapshot).extracting(MasterDataSnapshot.LayoutDto::rowHeight).containsExactly(60, 72);

        layouts.setRowHeight(DeviceType.PHONE, 90);
        flush();
        assertThat(masterData.snapshot().layouts().get(0).rowHeight()).isEqualTo(90);
        assertThatThrownBy(() -> layouts.setRowHeight(DeviceType.PHONE, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> layouts.setRowHeight(DeviceType.PHONE, 200)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void copyingTakesOverArrangementAndColumnsButKeepsTheRowHeight() {
        layouts.setMode(DeviceType.TABLET, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.TABLET); // 6 columns
        layouts.placeArticle(root.getId(), 1, cola);
        MenuFolder warm = layouts.createFolder(root.getId(), 3, "Warm", "#e53935");
        layouts.placeArticle(warm.getId(), 0, coffee);
        flush();

        layouts.copyLayout(DeviceType.TABLET, DeviceType.PHONE);
        flush();

        var phone = masterData.snapshot().layouts().get(0);
        assertThat(phone.mode()).isEqualTo("CUSTOM");
        assertThat(phone.columns()).isEqualTo(6);
        assertThat(phone.rowHeight()).isEqualTo(60);
        assertThat(phone.root().slots()).extracting(MasterDataSnapshot.SlotDto::position).startsWith(1, 3);
        assertThat(phone.root().slots().get(1).folder().name()).isEqualTo("Warm");
        // the tablet is untouched, and both are independent copies
        assertThat(layouts.placementCounts(DeviceType.TABLET)).containsEntry(cola, 1L);
        assertThat(layouts.placementCounts(DeviceType.PHONE)).containsEntry(cola, 1L).containsEntry(coffee, 1L);
        assertThatThrownBy(() -> layouts.copyLayout(DeviceType.PHONE, DeviceType.PHONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void severalSlotsMoveToTheFirstFreePlacesAndAreRemovedTogether() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        MenuFolder sub = layouts.createFolder(root.getId(), 5, "Sub", null);
        layouts.placeArticle(sub.getId(), 0, beer); // occupied place in the target
        layouts.placeArticle(root.getId(), 0, cola);
        layouts.placeArticle(root.getId(), 1, coffee);
        flush();
        long colaSlot = layouts.slots(root.getId()).stream().filter(x -> x.getArticle() != null
                && x.getArticle().getId() == cola).findFirst().orElseThrow().getId();
        long coffeeSlot = layouts.slots(root.getId()).stream().filter(x -> x.getArticle() != null
                && x.getArticle().getId() == coffee).findFirst().orElseThrow().getId();

        layouts.moveSlots(List.of(coffeeSlot, colaSlot), sub.getId(), 0);
        flush();

        assertThat(positions(sub.getId())).containsEntry(beer, 0).containsEntry(cola, 1).containsEntry(coffee, 2);
        assertThat(layouts.slots(root.getId())).hasSize(1); // only the folder is left

        layouts.removeSlots(List.of(colaSlot, coffeeSlot));
        flush();
        assertThat(positions(sub.getId())).containsOnlyKeys(beer);
    }

    @Test
    void removingAFolderTogetherWithSlotsInsideItIsFine() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        MenuFolder sub = layouts.createFolder(root.getId(), 0, "Sub", null);
        layouts.placeArticle(sub.getId(), 0, beer);
        flush();
        long folderSlot = layouts.slots(root.getId()).get(0).getId();
        long beerSlot = layouts.slots(sub.getId()).get(0).getId();

        layouts.removeSlots(List.of(beerSlot, folderSlot));
        flush();

        assertThat(layouts.slots(root.getId())).isEmpty();
    }

    @Test
    void placementCountsShowArticlesArrangedMoreThanOnce() {
        layouts.setMode(DeviceType.PHONE, LayoutMode.CUSTOM);
        MenuFolder root = layouts.root(DeviceType.PHONE);
        MenuFolder sub = layouts.createFolder(root.getId(), 1, "Sub", null);
        layouts.placeArticle(root.getId(), 0, cola);
        layouts.placeArticle(sub.getId(), 0, cola);
        layouts.placeArticle(sub.getId(), 1, beer);
        flush();

        assertThat(layouts.placementCounts(DeviceType.PHONE)).containsEntry(cola, 2L).containsEntry(beer, 1L)
                .doesNotContainKey(coffee);
    }

    private java.util.Map<Long, Integer> positions(long folderId) {
        return layouts.slots(folderId).stream()
                .collect(java.util.stream.Collectors.toMap(s -> s.getArticle().getId(), MenuSlot::getPosition));
    }

    private long articleId(String name) {
        return articles.findAll().stream().filter(a -> a.getName().equals(name)).findFirst().orElseThrow().getId();
    }

    private MenuSlot slotAt(long folderId, int position) {
        List<MenuSlot> slots = layouts.slots(folderId);
        return slots.stream().filter(s -> s.getPosition() == position).findFirst().orElseThrow();
    }

    private void flush() {
        em.flush();
        em.clear();
    }
}
