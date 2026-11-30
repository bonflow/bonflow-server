package ch.bonflow.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import ch.bonflow.TestcontainersConfiguration;
import ch.bonflow.masterdata.Area;
import ch.bonflow.masterdata.AreaRepository;
import ch.bonflow.masterdata.Article;
import ch.bonflow.masterdata.ArticleCategory;
import ch.bonflow.masterdata.ArticleCategoryRepository;
import ch.bonflow.masterdata.ArticleRepository;
import ch.bonflow.masterdata.DiningTable;
import ch.bonflow.masterdata.DiningTableRepository;
import ch.bonflow.masterdata.ModifierGroup;
import ch.bonflow.masterdata.ModifierGroupRepository;
import ch.bonflow.masterdata.PaymentMethod;
import ch.bonflow.masterdata.PaymentMethodRepository;
import ch.bonflow.masterdata.SettingsService;
import ch.bonflow.masterdata.Station;
import ch.bonflow.masterdata.StationRepository;
import ch.bonflow.routing.TicketKind;
import ch.bonflow.routing.TicketService;
import ch.bonflow.routing.TicketStatus;
import ch.bonflow.routing.TicketSummary;
import ch.bonflow.users.AppUser;
import ch.bonflow.users.WaiterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Order submission, routing into station tickets, follow-ups, storno and the REST surface. */
@SpringBootTest(properties = "bonflow.security.jwt-secret=test-secret-test-secret-test-secret-0123")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, OrderFlowTests.CollectorConfig.class})
@Transactional
class OrderFlowTests {

    static class EventCollector {
        final List<OrderSubmitted> events = new java.util.concurrent.CopyOnWriteArrayList<>();

        @EventListener
        void on(OrderSubmitted event) {
            events.add(event);
        }
    }

    @TestConfiguration
    static class CollectorConfig {
        @Bean
        EventCollector eventCollector() {
            return new EventCollector();
        }
    }

    @Autowired
    OrderService orders;
    @Autowired
    TicketService tickets;
    @Autowired
    WaiterService waiters;
    @Autowired
    MockMvc mvc;
    @Autowired
    AreaRepository areas;
    @Autowired
    DiningTableRepository tables;
    @Autowired
    StationRepository stations;
    @Autowired
    ArticleCategoryRepository categories;
    @Autowired
    ModifierGroupRepository modifierGroups;
    @Autowired
    ArticleRepository articles;
    @Autowired
    EventCollector collector;
    @Autowired
    SettingsService settings;
    @Autowired
    PaymentMethodRepository paymentMethods;

    long waiterId;
    long tableId;
    long kitchenId;
    long barId;
    Article schnitzel;
    Article beer;
    Article noStation;
    ModifierGroup cooking;
    ModifierGroup extras;

    @BeforeEach
    void data() {
        collector.events.clear();
        AppUser anna = new AppUser();
        anna.setDisplayName("Anna");
        anna.setLogin("anna");
        waiterId = waiters.save(anna, "1234").getId();

        Area hall = new Area();
        hall.setName("Saal");
        areas.save(hall);
        DiningTable table = new DiningTable();
        table.setArea(hall);
        table.setLabel("T1");
        tableId = tables.save(table).getId();

        Station kitchen = station("Küche");
        Station bar = station("Bar");
        kitchenId = kitchen.getId();
        barId = bar.getId();

        cooking = new ModifierGroup();
        cooking.setName("Garstufe");
        cooking.setModifierNames(List.of("rare", "medium"));
        modifierGroups.save(cooking);
        extras = new ModifierGroup();
        extras.setName("Extras");
        extras.setMultiSelect(true);
        extras.setModifierNames(List.of("Käse", "Speck"));
        modifierGroups.save(extras);

        schnitzel = article("Schnitzel", category("Hauptgang", kitchen));
        schnitzel.setModifierGroups(Set.of(cooking, extras));
        beer = article("Bier", category("Getränke", bar));
        noStation = article("Rätsel", category("Ohne Station", null));
        articles.saveAll(List.of(schnitzel, beer, noStation));
    }

    @Test
    void soldOutArticlesCannotBeOrderedUntilTheyAreAvailableAgain() {
        beer.setSoldOut(true);
        articles.saveAndFlush(beer);

        assertThatThrownBy(() -> orders.submit(order(UUID.randomUUID(), line(beer, 1)), waiterId))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("sold out");

        beer.setSoldOut(false);
        articles.saveAndFlush(beer);
        assertThat(orders.submit(order(UUID.randomUUID(), line(beer, 1)), waiterId).created()).isTrue();
    }

    @Test
    void submitSplitsItemsIntoOneTicketPerStation() {
        OrderResult result = orders.submit(order(UUID.randomUUID(), line(schnitzel, 2), line(beer, 1),
                line(beer, 3)), waiterId);

        assertThat(result.created()).isTrue();
        OrderView view = result.order();
        assertThat(view.status()).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(view.items()).hasSize(3);
        assertThat(view.tickets()).hasSize(2).allSatisfy(t -> {
            assertThat(t.kind()).isEqualTo(TicketKind.NEW);
            assertThat(t.status()).isEqualTo(TicketStatus.NEW);
            assertThat(t.submissionNo()).isEqualTo(1);
        });
        assertThat(ticketOf(view, kitchenId).itemIds()).hasSize(1);
        assertThat(ticketOf(view, barId).itemIds()).hasSize(2);
        assertThat(collector.events).singleElement().satisfies(e -> {
            assertThat(e.orderId()).isEqualTo(view.id());
            assertThat(e.kind()).isEqualTo(TicketKind.NEW);
            assertThat(e.ticketIds()).hasSize(2);
        });
    }

    @Test
    void submittingTheSameIdTwiceCreatesNothingNew() {
        UUID id = UUID.randomUUID();
        SubmitOrder cmd = order(id, line(schnitzel, 1), line(beer, 1));
        orders.submit(cmd, waiterId);
        OrderResult again = orders.submit(cmd, waiterId);

        assertThat(again.created()).isFalse();
        assertThat(again.order().tickets()).hasSize(2);
        assertThat(again.order().items()).hasSize(2);
        assertThat(collector.events).hasSize(1);
    }

    @Test
    void sameIdFromAnotherWaiterIsAConflict() {
        UUID id = UUID.randomUUID();
        orders.submit(order(id, line(beer, 1)), waiterId);
        assertThatThrownBy(() -> orders.submit(order(id, line(beer, 1)), waiterId + 1000))
                .isInstanceOf(OrderConflictException.class);
    }

    @Test
    void followUpCreatesAdditionTicketsOnly() {
        UUID id = UUID.randomUUID();
        OrderView first = orders.submit(order(id, line(schnitzel, 1)), waiterId).order();

        OrderView second = orders.addItems(id, new AddItems(2, List.of(line(beer, 2))));

        assertThat(second.items()).hasSize(2);
        assertThat(second.tickets()).hasSize(2);
        TicketSummary addition = ticketOf(second, barId);
        assertThat(addition.kind()).isEqualTo(TicketKind.ADDITION);
        assertThat(addition.submissionNo()).isEqualTo(2);
        // the already handed over ticket is untouched
        assertThat(ticketOf(second, kitchenId).id()).isEqualTo(ticketOf(first, kitchenId).id());
        assertThat(collector.events).extracting(OrderSubmitted::kind)
                .containsExactly(TicketKind.NEW, TicketKind.ADDITION);
    }

    @Test
    void followUpWithStaleSubmissionNumberIsRejected() {
        UUID id = UUID.randomUUID();
        orders.submit(order(id, line(beer, 1)), waiterId);
        orders.addItems(id, new AddItems(2, List.of(line(beer, 1))));
        // retry of the same request
        assertThatThrownBy(() -> orders.addItems(id, new AddItems(2, List.of(line(beer, 1)))))
                .isInstanceOf(OrderConflictException.class);
    }

    @Test
    void cancellingItemsCreatesStornoTicketAtTheirStation() {
        UUID id = UUID.randomUUID();
        OrderView view = orders.submit(order(id, line(schnitzel, 1), line(beer, 1)), waiterId).order();
        long beerItem = ticketOf(view, barId).itemIds().get(0);

        OrderView after = orders.cancelItems(id, Set.of(beerItem));

        assertThat(after.status()).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(after.items()).filteredOn(i -> i.id() == beerItem).singleElement()
                .satisfies(i -> assertThat(i.status()).isEqualTo(ItemStatus.CANCELLED));
        List<TicketSummary> storno = after.tickets().stream().filter(t -> t.kind() == TicketKind.STORNO).toList();
        assertThat(storno).singleElement().satisfies(t -> {
            assertThat(t.stationId()).isEqualTo(barId);
            assertThat(t.itemIds()).containsExactly(beerItem);
        });
        assertThatThrownBy(() -> orders.cancelItems(id, Set.of(beerItem)))
                .isInstanceOf(OrderRejectedException.class);
    }

    @Test
    void cancellingEverythingCancelsTheOrder() {
        UUID id = UUID.randomUUID();
        OrderView view = orders.submit(order(id, line(beer, 1)), waiterId).order();
        OrderView after = orders.cancelItems(id, Set.copyOf(ticketOf(view, barId).itemIds()));
        assertThat(after.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThatThrownBy(() -> orders.addItems(id, new AddItems(2, List.of(line(beer, 1)))))
                .isInstanceOf(OrderRejectedException.class);
    }

    @Test
    void completedOrdersAreNotOpenAnymore() {
        UUID id = UUID.randomUUID();
        orders.submit(order(id, line(beer, 1)), waiterId);
        assertThat(orders.openOrdersOfTable(tableId)).extracting(OrderView::id).containsExactly(id);

        assertThat(orders.complete(id).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(orders.openOrdersOfTable(tableId)).isEmpty();
        assertThatThrownBy(() -> orders.complete(id)).isInstanceOf(OrderRejectedException.class);
    }

    @Test
    void followUpsCanBeSwitchedOff() {
        UUID id = UUID.randomUUID();
        orders.submit(order(id, line(beer, 1)), waiterId);
        settings.setFollowUpEnabled(false);

        assertThatThrownBy(() -> orders.addItems(id, new AddItems(2, List.of(line(beer, 1)))))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("disabled");
    }

    @Test
    void withoutManualCompletionAnOrderIsDoneWhenAllStationsAreDone() {
        settings.setCompletionEnabled(false);
        UUID id = UUID.randomUUID();
        OrderView view = orders.submit(order(id, line(schnitzel, 1), line(beer, 1)), waiterId).order();

        assertThatThrownBy(() -> orders.complete(id)).isInstanceOf(OrderRejectedException.class);

        long kitchen = ticketOf(view, kitchenId).id();
        tickets.advance(kitchen);
        tickets.advance(kitchen);
        assertThat(orders.get(id).status()).isEqualTo(OrderStatus.SUBMITTED);

        long bar = ticketOf(view, barId).id();
        tickets.advance(bar);
        tickets.advance(bar);
        assertThat(orders.get(id).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(orders.openOrdersOfTable(tableId)).isEmpty();
    }

    @Test
    void withManualCompletionDoneStationsLeaveTheOrderOpen() {
        UUID id = UUID.randomUUID();
        OrderView view = orders.submit(order(id, line(beer, 1)), waiterId).order();
        long bar = ticketOf(view, barId).id();
        tickets.advance(bar);
        tickets.advance(bar);

        assertThat(orders.get(id).status()).isEqualTo(OrderStatus.SUBMITTED);
    }

    @Test
    void invalidOrdersAreRejected() {
        assertThatThrownBy(() -> orders.submit(order(UUID.randomUUID(), line(noStation, 1)), waiterId))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("no station");

        beer.setActive(false);
        articles.saveAndFlush(beer);
        assertThatThrownBy(() -> orders.submit(order(UUID.randomUUID(), line(beer, 1)), waiterId))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("inactive");

        assertThatThrownBy(() -> orders.submit(
                new SubmitOrder(UUID.randomUUID(), tableId + 999, null, List.of(line(schnitzel, 1))), waiterId))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("table");
    }

    @Test
    void modifiersMustBelongToTheArticleAndRespectSingleSelect() {
        long rare = cooking.getModifiers().get(0).getId();
        long medium = cooking.getModifiers().get(1).getId();
        long cheese = extras.getModifiers().get(0).getId();
        long bacon = extras.getModifiers().get(1).getId();

        OrderView ok = orders.submit(order(UUID.randomUUID(),
                new NewItem(schnitzel.getId(), 1, "ohne Salz", 2, Set.of(rare, cheese, bacon))), waiterId).order();
        assertThat(ok.items().get(0).modifierIds()).containsExactlyInAnyOrder(rare, cheese, bacon);
        assertThat(ok.items().get(0).course()).isEqualTo(2);

        assertThatThrownBy(() -> orders.submit(order(UUID.randomUUID(),
                new NewItem(schnitzel.getId(), 1, null, null, Set.of(rare, medium))), waiterId))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("Only one choice");
        assertThatThrownBy(() -> orders.submit(order(UUID.randomUUID(),
                new NewItem(beer.getId(), 1, null, null, Set.of(rare))), waiterId))
                .isInstanceOf(OrderRejectedException.class).hasMessageContaining("not available");
    }

    @Test
    void ticketStateMachine() {
        OrderView view = orders.submit(order(UUID.randomUUID(), line(beer, 1)), waiterId).order();
        long ticket = ticketOf(view, barId).id();

        assertThat(tickets.advance(ticket).status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(tickets.find(ticket)).get().satisfies(t -> assertThat(t.doneAt()).isNull());
        TicketSummary done = tickets.advance(ticket);
        assertThat(done.status()).isEqualTo(TicketStatus.DONE);
        assertThat(done.doneAt()).isNotNull();
        assertThatThrownBy(() -> tickets.advance(ticket)).isInstanceOf(IllegalStateException.class);
        TicketSummary recalled = tickets.recall(ticket);
        assertThat(recalled.status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(recalled.doneAt()).isNull();
        assertThatThrownBy(() -> tickets.recall(ticket)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void historyCanBeFilteredByTableWaiterStatusAndTime() {
        AppUser ben = new AppUser();
        ben.setDisplayName("Ben");
        ben.setLogin("ben");
        long benId = waiters.save(ben, "5678").getId();
        DiningTable other = new DiningTable();
        other.setArea(areas.findAll().get(0));
        other.setLabel("T2");
        long otherTable = tables.save(other).getId();

        UUID annaOrder = UUID.randomUUID();
        orders.submit(order(annaOrder, line(beer, 1), line(schnitzel, 2)), waiterId);
        UUID benOrder = UUID.randomUUID();
        orders.submit(new SubmitOrder(benOrder, otherTable, "Geburtstag", List.of(line(beer, 1))), benId);
        orders.complete(benOrder);

        assertThat(orders.search(OrderFilter.none(), 50)).extracting(OrderSummary::id)
                .containsExactlyInAnyOrder(annaOrder, benOrder);
        assertThat(orders.search(new OrderFilter(null, null, otherTable, null, null), 50))
                .singleElement().satisfies(s -> {
                    assertThat(s.id()).isEqualTo(benOrder);
                    assertThat(s.tableLabel()).isEqualTo("T2");
                    assertThat(s.waiterName()).isEqualTo("Ben");
                    assertThat(s.note()).isEqualTo("Geburtstag");
                    assertThat(s.status()).isEqualTo(OrderStatus.COMPLETED);
                });
        assertThat(orders.search(new OrderFilter(null, null, null, waiterId, OrderStatus.SUBMITTED), 50))
                .singleElement().satisfies(s -> {
                    assertThat(s.id()).isEqualTo(annaOrder);
                    assertThat(s.activeItems()).isEqualTo(2);
                });
        Instant now = Instant.now();
        assertThat(orders.search(new OrderFilter(now.minusSeconds(3600), now.plusSeconds(3600), null, null, null), 50))
                .hasSize(2);
        assertThat(orders.search(new OrderFilter(now.plusSeconds(60), null, null, null, null), 50)).isEmpty();
        assertThat(orders.search(OrderFilter.none(), 1)).hasSize(1);
    }

    @Test
    void restFlow() throws Exception {
        UUID id = UUID.randomUUID();
        String body = """
                {"id":"%s","tableId":%d,"items":[{"articleId":%d,"quantity":2},{"articleId":%d,"quantity":1}]}
                """.formatted(id, tableId, schnitzel.getId(), beer.getId());

        mvc.perform(post("/api/v1/orders").with(asWaiter()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        // retry: same order, no new tickets
        mvc.perform(post("/api/v1/orders").with(asWaiter()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders/" + id).with(asWaiter())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/tables/" + tableId + "/orders").with(asWaiter()))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/orders/" + id + "/items").with(asWaiter()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submissionNo\":2,\"items\":[{\"articleId\":" + beer.getId()
                                + ",\"quantity\":1}]}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/orders/" + id + "/items").with(asWaiter()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submissionNo\":2,\"items\":[{\"articleId\":" + beer.getId()
                                + ",\"quantity\":1}]}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/orders/" + id + "/completion").with(asWaiter())).andExpect(status().isOk());
    }

    @Test
    void cashPaymentStoresAmountTenderedAndChange() {
        PaymentMethod cash = paymentMethods.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(PaymentMethod::isCash).findFirst().orElseThrow();
        assertThat(cash.getName()).isEqualTo("Bar");

        OrderView view = orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null,
                List.of(line(beer, 2), line(schnitzel, 1)), new PaymentInfo(cash.getId(), new BigDecimal("50"))),
                waiterId).order();

        assertThat(view.payments()).singleElement().satisfies(p -> {
            assertThat(p.methodName()).isEqualTo("Bar");
            assertThat(p.amount()).isEqualByComparingTo("30.00");
            assertThat(p.tendered()).isEqualByComparingTo("50");
            assertThat(p.change()).isEqualByComparingTo("20.00");
            assertThat(p.submissionNo()).isEqualTo(1);
        });
        assertThat(view.tickets()).isNotEmpty();
    }

    @Test
    void cashMustCoverTheAmountAndRejectedPaymentsAreRejected() {
        PaymentMethod cash = paymentMethods.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(PaymentMethod::isCash).findFirst().orElseThrow();

        assertThatThrownBy(() -> orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null, List.of(line(beer, 2)),
                new PaymentInfo(cash.getId(), new BigDecimal("19.95"))), waiterId))
                .isInstanceOf(OrderRejectedException.class);
        assertThatThrownBy(() -> orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null, List.of(line(beer, 2)),
                new PaymentInfo(cash.getId(), null)), waiterId))
                .isInstanceOf(OrderRejectedException.class);
        assertThatThrownBy(() -> orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null, List.of(line(beer, 2)),
                new PaymentInfo(-1L, null)), waiterId))
                .isInstanceOf(OrderRejectedException.class);
    }

    @Test
    void otherMethodsNeedNoAmountAndFollowUpsAreRecordedPerSubmission() {
        PaymentMethod twint = new PaymentMethod();
        twint.setName("T-Twint");
        twint.setSortOrder(5);
        twint = paymentMethods.save(twint);
        UUID id = UUID.randomUUID();
        orders.submit(new SubmitOrder(id, tableId, null, List.of(line(beer, 1)),
                new PaymentInfo(twint.getId(), new BigDecimal("999"))), waiterId);

        OrderView view = orders.addItems(id,
                new AddItems(2, List.of(line(schnitzel, 2)), new PaymentInfo(twint.getId(), null)));

        assertThat(view.payments()).extracting(OrderView.PaymentView::submissionNo, OrderView.PaymentView::methodName)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "T-Twint"),
                        org.assertj.core.groups.Tuple.tuple(2, "T-Twint"));
        assertThat(view.payments()).extracting(OrderView.PaymentView::amount)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("10.00"), new BigDecimal("20.00"));
        assertThat(view.payments()).allSatisfy(p -> {
            assertThat(p.tendered()).isNull();
            assertThat(p.change()).isNull();
        });
    }

    @Test
    void paymentReportSumsPerMethodWithinThePeriod() {
        PaymentMethod cash = paymentMethods.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(PaymentMethod::isCash).findFirst().orElseThrow();
        PaymentMethod twint = new PaymentMethod();
        twint.setName("T-Twint2");
        twint = paymentMethods.save(twint);
        Instant before = Instant.now().minusSeconds(60);
        orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null, List.of(line(beer, 1)),
                new PaymentInfo(cash.getId(), new BigDecimal("10"))), waiterId);
        orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null, List.of(line(beer, 2)),
                new PaymentInfo(cash.getId(), new BigDecimal("50"))), waiterId);
        orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null, List.of(line(schnitzel, 1)),
                new PaymentInfo(twint.getId(), null)), waiterId);
        orders.submit(order(UUID.randomUUID(), line(beer, 1)), waiterId); // no payment recorded

        PaymentReport report = orders.paymentReport(before, Instant.now().plusSeconds(60));

        assertThat(report.count()).isEqualTo(3);
        assertThat(report.total()).isEqualByComparingTo("40.00");
        assertThat(report.methods()).extracting(PaymentReport.MethodTotal::methodName,
                PaymentReport.MethodTotal::count).containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("Bar", 2),
                        org.assertj.core.groups.Tuple.tuple("T-Twint2", 1));
        assertThat(report.lines()).extracting(PaymentReport.Line::tableLabel, PaymentReport.Line::waiterName)
                .containsOnly(org.assertj.core.groups.Tuple.tuple("T1", "Anna"));
        assertThat(orders.paymentReport(before.minusSeconds(3600), before).count()).isZero();
        assertThat(report.cancelledTotal()).isEqualByComparingTo("0");
    }

    @Test
    void cancelledItemsAreDeductedFromThePaymentOfTheirSubmissionAndExported() {
        PaymentMethod cash = paymentMethods.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(PaymentMethod::isCash).findFirst().orElseThrow();
        Instant before = Instant.now().minusSeconds(60);
        OrderView view = orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null,
                List.of(line(beer, 2), line(schnitzel, 1)), new PaymentInfo(cash.getId(), new BigDecimal("50"))),
                waiterId).order();
        long beerItem = view.items().stream().filter(i -> i.articleId() == beer.getId()).findFirst().orElseThrow().id();
        orders.cancelItems(view.id(), Set.of(beerItem));

        PaymentReport report = orders.paymentReport(before, Instant.now().plusSeconds(60));

        assertThat(report.lines()).singleElement().satisfies(l -> {
            assertThat(l.amount()).isEqualByComparingTo("30.00");
            assertThat(l.cancelled()).isEqualByComparingTo("20.00");
            assertThat(l.net()).isEqualByComparingTo("10.00");
        });
        assertThat(report.total()).isEqualByComparingTo("10.00");
        assertThat(report.cancelledTotal()).isEqualByComparingTo("20.00");
        assertThat(report.methods()).singleElement().satisfies(m -> {
            assertThat(m.amount()).isEqualByComparingTo("10.00");
            assertThat(m.cancelled()).isEqualByComparingTo("20.00");
        });
        String csv = report.toCsv(java.time.ZoneId.of("Europe/Zurich"));
        assertThat(csv).startsWith("\uFEFFZeit;Tisch;Bedienung;Zahlmittel;Betrag;Storniert;Netto;Erhalten;Rückgeld\n");
        assertThat(csv).contains(";T1;Anna;Bar;30.00;20.00;10.00;50.00;20.00\n");
    }

    @Test
    void inactivePaymentMethodsAreRejected() {
        PaymentMethod old = new PaymentMethod();
        old.setName("T-Alt");
        old.setActive(false);
        PaymentMethod saved = paymentMethods.save(old);

        assertThatThrownBy(() -> orders.submit(new SubmitOrder(UUID.randomUUID(), tableId, null,
                List.of(line(beer, 1)), new PaymentInfo(saved.getId(), null)), waiterId))
                .isInstanceOf(OrderRejectedException.class);
    }

    @Test
    void restValidationAndErrors() throws Exception {
        mvc.perform(post("/api/v1/orders").with(asWaiter()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"tableId\":" + tableId + ",\"items\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/orders").with(asWaiter()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"tableId\":" + tableId
                                + ",\"items\":[{\"articleId\":" + noStation.getId() + ",\"quantity\":1}]}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/orders/" + UUID.randomUUID()).with(asWaiter()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/orders/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor asWaiter() {
        return jwt().jwt(j -> j.subject(Long.toString(waiterId))).authorities(
                new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_WAITER"));
    }

    private SubmitOrder order(UUID id, NewItem... lines) {
        return new SubmitOrder(id, tableId, null, List.of(lines));
    }

    private static NewItem line(Article article, int quantity) {
        return new NewItem(article.getId(), quantity, null, null, null);
    }

    private static TicketSummary ticketOf(OrderView view, long stationId) {
        return view.tickets().stream().filter(t -> t.stationId() == stationId && t.kind() != TicketKind.STORNO)
                .findFirst().orElseThrow();
    }

    private Station station(String name) {
        Station station = new Station();
        station.setName(name);
        return stations.save(station);
    }

    private ArticleCategory category(String name, Station defaultStation) {
        ArticleCategory category = new ArticleCategory();
        category.setName(name);
        category.setDefaultStation(defaultStation);
        return categories.save(category);
    }

    private Article article(String name, ArticleCategory category) {
        Article article = new Article();
        article.setName(name);
        article.setCategory(category);
        article.setPrice(new BigDecimal("10.00"));
        return article;
    }
}
