package ch.bonflow.ordering;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import ch.bonflow.masterdata.Article;
import ch.bonflow.masterdata.ArticleRepository;
import ch.bonflow.masterdata.DiningTable;
import ch.bonflow.masterdata.DiningTableRepository;
import ch.bonflow.masterdata.Modifier;
import ch.bonflow.masterdata.ModifierGroup;
import ch.bonflow.masterdata.PaymentMethod;
import ch.bonflow.masterdata.PaymentMethodRepository;
import ch.bonflow.masterdata.SettingsService;
import ch.bonflow.masterdata.Station;
import ch.bonflow.routing.TicketKind;
import ch.bonflow.routing.TicketService;
import ch.bonflow.routing.TicketService.RoutedItem;
import ch.bonflow.routing.TicketStatus;
import ch.bonflow.routing.TicketStatusChanged;
import ch.bonflow.routing.TicketSummary;
import ch.bonflow.users.WaiterService;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Order lifecycle: {@code SUBMITTED} → {@code COMPLETED} or {@code CANCELLED}. Every submission
 * (initial, follow-up, storno) creates new station tickets in the same transaction and publishes
 * {@link OrderSubmitted}; tickets that were already handed to a station are never changed.
 */
@Service
public class OrderService {

    private final CustomerOrderRepository orders;
    private final DiningTableRepository tables;
    private final ArticleRepository articles;
    private final TicketService tickets;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final WaiterService waiters;
    private final SettingsService settings;
    private final PaymentMethodRepository paymentMethods;
    private final OrderPaymentRepository payments;

    OrderService(CustomerOrderRepository orders, DiningTableRepository tables, ArticleRepository articles,
            TicketService tickets, ApplicationEventPublisher events, Clock clock, WaiterService waiters,
            SettingsService settings, PaymentMethodRepository paymentMethods, OrderPaymentRepository payments) {
        this.paymentMethods = paymentMethods;
        this.payments = payments;
        this.waiters = waiters;
        this.settings = settings;
        this.orders = orders;
        this.tables = tables;
        this.articles = articles;
        this.tickets = tickets;
        this.events = events;
        this.clock = clock;
    }

    /** Idempotent: a known order id returns the stored order without creating tickets again. */
    @Transactional
    public OrderResult submit(SubmitOrder cmd, long waiterId) {
        var existing = orders.findById(cmd.id());
        if (existing.isPresent()) {
            if (!existing.get().getWaiterId().equals(waiterId)) {
                throw new OrderConflictException("Order id is already used by another waiter");
            }
            return new OrderResult(view(existing.get()), false);
        }
        DiningTable table = tables.findById(cmd.tableId()).filter(DiningTable::isActive)
                .orElseThrow(() -> new OrderRejectedException("Unknown or inactive table " + cmd.tableId()));

        CustomerOrder order = new CustomerOrder(cmd.id(), table.getId(), waiterId, clock.instant(), cmd.note());
        Map<OrderItem, Long> routed = buildItems(order, cmd.items(), 1);
        orders.saveAndFlush(order); // assigns item ids, needed for the tickets
        recordPayment(order, 1, cmd.payment(), cmd.items());
        createTickets(order, 1, TicketKind.NEW, routed);
        return new OrderResult(view(order), true);
    }

    @Transactional
    public OrderView addItems(UUID orderId, AddItems cmd) {
        if (!settings.followUpEnabled()) {
            throw new OrderRejectedException("Follow-up orders are disabled, submit a new order");
        }
        CustomerOrder order = requireOpen(orderId);
        int next = order.lastSubmissionNo() + 1;
        if (cmd.submissionNo() != next) {
            throw new OrderConflictException(
                    "Expected submission " + next + " but got " + cmd.submissionNo() + ", reload the order");
        }
        Map<OrderItem, Long> routed = buildItems(order, cmd.items(), next);
        orders.flush(); // order is managed: flush persists the new items in place (save() would merge copies)
        recordPayment(order, next, cmd.payment(), cmd.items());
        createTickets(order, next, TicketKind.ADDITION, routed);
        return view(order);
    }

    /** Cancels items; items that were already ticketed produce a STORNO ticket at their station. */
    @Transactional
    public OrderView cancelItems(UUID orderId, Set<Long> itemIds) {
        CustomerOrder order = requireOpen(orderId);
        if (itemIds == null || itemIds.isEmpty()) {
            throw new OrderRejectedException("No items to cancel");
        }
        Map<Long, OrderItem> byId = order.getItems().stream()
                .collect(Collectors.toMap(OrderItem::getId, i -> i));
        List<OrderItem> toCancel = new ArrayList<>();
        for (Long id : itemIds) {
            OrderItem item = byId.get(id);
            if (item == null) {
                throw new OrderRejectedException("Item " + id + " does not belong to this order");
            }
            if (item.getStatus() == ItemStatus.CANCELLED) {
                throw new OrderRejectedException("Item " + id + " is already cancelled");
            }
            toCancel.add(item);
        }
        Map<Long, Long> stationOfItem = tickets.stationsOfItems(itemIds);
        List<RoutedItem> storno = toCancel.stream()
                .filter(i -> stationOfItem.containsKey(i.getId()))
                .map(i -> new RoutedItem(i.getId(), stationOfItem.get(i.getId())))
                .toList();

        toCancel.forEach(OrderItem::cancel);
        if (!order.hasActiveItems()) {
            order.cancel();
        }
        orders.flush();
        if (!storno.isEmpty()) {
            int submissionNo = order.lastSubmissionNo();
            publish(order, submissionNo, TicketKind.STORNO,
                    tickets.createTickets(order.getId(), submissionNo, TicketKind.STORNO, storno));
        }
        return view(order);
    }

    /** The table is done (e.g. paid); no further items can be added. */
    @Transactional
    public OrderView complete(UUID orderId) {
        if (!settings.completionEnabled()) {
            throw new OrderRejectedException("Orders are completed automatically, manual completion is disabled");
        }
        CustomerOrder order = requireOpen(orderId);
        order.complete();
        return view(order);
    }

    /**
     * With manual completion switched off, an order is done when every station has finished the
     * tickets of its items (cancellation tickets do not count).
     */
    @EventListener
    @Transactional
    public void on(TicketStatusChanged event) {
        if (event.status() != TicketStatus.DONE || settings.completionEnabled()) {
            return;
        }
        tickets.find(event.ticketId()).ifPresent(ticket -> orders.findById(ticket.orderId())
                .filter(order -> order.getStatus() == OrderStatus.SUBMITTED)
                .filter(order -> tickets.ticketsOfOrder(order.getId()).stream()
                        .filter(t -> t.kind() != TicketKind.STORNO)
                        .allMatch(t -> t.status() == TicketStatus.DONE))
                .ifPresent(CustomerOrder::complete));
    }

    /** Payments with {@code from <= paidAt < to}, oldest first, with net totals per payment method. */
    @Transactional(readOnly = true)
    public PaymentReport paymentReport(Instant from, Instant to) {
        List<OrderPayment> found = payments.findAllByPaidAtGreaterThanEqualAndPaidAtLessThanOrderByPaidAt(from, to);
        Map<UUID, CustomerOrder> orderOf = orders.findAllById(
                found.stream().map(OrderPayment::getOrderId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(CustomerOrder::getId, o -> o));
        Map<Long, String> tableLabel = tables.findAllById(
                orderOf.values().stream().map(CustomerOrder::getDiningTableId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(DiningTable::getId, DiningTable::getLabel));
        Map<Long, String> waiterName = new HashMap<>();
        orderOf.values().stream().map(CustomerOrder::getWaiterId).distinct()
                .forEach(id -> waiterName.put(id, waiters.displayName(id).orElse("?")));

        Map<Long, BigDecimal> priceOf = articles.findAllById(orderOf.values().stream()
                .flatMap(o -> o.getItems().stream()).map(OrderItem::getArticleId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Article::getId, Article::getPrice));

        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, BigDecimal> sums = new LinkedHashMap<>();
        Map<String, BigDecimal> cancelledSums = new LinkedHashMap<>();
        List<PaymentReport.Line> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal cancelledTotal = BigDecimal.ZERO;
        for (OrderPayment p : found) {
            CustomerOrder o = orderOf.get(p.getOrderId());
            // items of the same submission that were cancelled after the payment
            BigDecimal cancelled = o.getItems().stream()
                    .filter(i -> i.getSubmissionNo() == p.getSubmissionNo() && i.getStatus() == ItemStatus.CANCELLED)
                    .map(i -> priceOf.getOrDefault(i.getArticleId(), BigDecimal.ZERO)
                            .multiply(BigDecimal.valueOf(i.getQuantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .min(p.getAmount());
            lines.add(new PaymentReport.Line(p.getPaidAt(), p.getOrderId(),
                    tableLabel.getOrDefault(o.getDiningTableId(), "?"), waiterName.get(o.getWaiterId()),
                    p.getMethodName(), p.getAmount(), cancelled, p.getTendered(), p.getChangeGiven()));
            counts.computeIfAbsent(p.getMethodName(), k -> new int[1])[0]++;
            sums.merge(p.getMethodName(), p.getAmount().subtract(cancelled), BigDecimal::add);
            cancelledSums.merge(p.getMethodName(), cancelled, BigDecimal::add);
            total = total.add(p.getAmount()).subtract(cancelled);
            cancelledTotal = cancelledTotal.add(cancelled);
        }
        List<PaymentReport.MethodTotal> methods = sums.entrySet().stream()
                .map(e -> new PaymentReport.MethodTotal(e.getKey(), counts.get(e.getKey())[0], e.getValue(),
                        cancelledSums.get(e.getKey())))
                .toList();
        return new PaymentReport(methods, found.size(), total, cancelledTotal, lines);
    }

    @Transactional(readOnly = true)
    public OrderView get(UUID orderId) {
        return view(orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId)));
    }

    /** Order history, newest first, at most {@code limit} rows. */
    @Transactional(readOnly = true)
    public List<OrderSummary> search(OrderFilter filter, int limit) {
        Specification<CustomerOrder> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (filter.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<Instant>get("createdAt"), filter.from()));
            }
            if (filter.to() != null) {
                predicates.add(cb.lessThan(root.<Instant>get("createdAt"), filter.to()));
            }
            if (filter.tableId() != null) {
                predicates.add(cb.equal(root.get("diningTableId"), filter.tableId()));
            }
            if (filter.waiterId() != null) {
                predicates.add(cb.equal(root.get("waiterId"), filter.waiterId()));
            }
            if (filter.status() != null) {
                predicates.add(cb.equal(root.get("status"), filter.status()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        List<CustomerOrder> found = orders.findAll(spec,
                PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        Map<Long, String> tableLabel = tables.findAllById(
                found.stream().map(CustomerOrder::getDiningTableId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(DiningTable::getId, DiningTable::getLabel));
        Map<Long, String> waiterName = new HashMap<>();
        found.stream().map(CustomerOrder::getWaiterId).distinct()
                .forEach(id -> waiterName.put(id, waiters.displayName(id).orElse("?")));
        return found.stream().map(o -> new OrderSummary(o.getId(), o.getDiningTableId(),
                tableLabel.getOrDefault(o.getDiningTableId(), "?"), o.getWaiterId(),
                waiterName.get(o.getWaiterId()), o.getStatus(), o.getCreatedAt(),
                (int) o.getItems().stream().filter(i -> i.getStatus() == ItemStatus.ACTIVE).count(),
                (int) o.getItems().stream().filter(i -> i.getStatus() == ItemStatus.CANCELLED).count(),
                o.getNote())).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderView> openOrdersOfTable(long tableId) {
        return orders.findAllByDiningTableIdAndStatusOrderByCreatedAt(tableId, OrderStatus.SUBMITTED).stream()
                .map(this::view)
                .toList();
    }

    private CustomerOrder requireOpen(UUID orderId) {
        CustomerOrder order = orders.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (order.getStatus() != OrderStatus.SUBMITTED) {
            throw new OrderRejectedException("Order is " + order.getStatus() + " and can no longer be changed");
        }
        return order;
    }

    /** Validates the lines and attaches them to the order; returns each new item with its station. */
    private Map<OrderItem, Long> buildItems(CustomerOrder order, List<NewItem> lines, int submissionNo) {
        Map<Long, Article> byId = articles.findAllById(
                lines.stream().map(NewItem::articleId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Article::getId, a -> a));
        Map<OrderItem, Long> routed = new LinkedHashMap<>();
        for (NewItem line : lines) {
            Article article = byId.get(line.articleId());
            if (article == null || !article.isActive()) {
                throw new OrderRejectedException("Unknown or inactive article " + line.articleId());
            }
            if (article.isSoldOut()) {
                throw new OrderRejectedException("Article '" + article.getName() + "' is sold out");
            }
            Station station = article.resolveStation();
            if (station == null) {
                throw new OrderRejectedException("Article '" + article.getName() + "' has no station assigned");
            }
            Set<Long> modifierIds = line.modifierIds() == null ? Set.of() : line.modifierIds();
            validateModifiers(article, modifierIds);
            OrderItem item = new OrderItem(order, article.getId(), line.quantity(), blankToNull(line.note()),
                    line.course(), submissionNo, modifierIds);
            order.addItem(item);
            routed.put(item, station.getId());
        }
        return routed;
    }

    /**
     * Stores how a submission was paid. The amount is computed from the article prices; for cash the
     * amount handed over must cover it and the change is stored with it.
     */
    private void recordPayment(CustomerOrder order, int submissionNo, PaymentInfo payment, List<NewItem> lines) {
        if (payment == null) {
            return;
        }
        PaymentMethod method = paymentMethods.findById(payment.methodId()).filter(PaymentMethod::isActive)
                .orElseThrow(() -> new OrderRejectedException("Unknown or inactive payment method " + payment.methodId()));
        Map<Long, Article> byId = articles.findAllById(
                lines.stream().map(NewItem::articleId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Article::getId, a -> a));
        BigDecimal amount = lines.stream()
                .map(l -> byId.get(l.articleId()).getPrice().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal tendered = null;
        BigDecimal change = null;
        if (method.isCash()) {
            tendered = payment.tendered();
            if (tendered == null || tendered.compareTo(amount) < 0) {
                throw new OrderRejectedException("Amount handed over does not cover " + amount);
            }
            change = tendered.subtract(amount);
        }
        payments.save(new OrderPayment(order.getId(), submissionNo, method.getId(), method.getName(), amount,
                tendered, change, clock.instant()));
    }

    private static void validateModifiers(Article article, Set<Long> modifierIds) {
        Map<Long, ModifierGroup> groupOf = new HashMap<>();
        for (ModifierGroup group : article.getModifierGroups()) {
            for (Modifier modifier : group.getModifiers()) {
                groupOf.put(modifier.getId(), group);
            }
        }
        Map<Long, Integer> chosenPerGroup = new HashMap<>();
        for (Long modifierId : modifierIds) {
            ModifierGroup group = groupOf.get(modifierId);
            if (group == null) {
                throw new OrderRejectedException(
                        "Modifier " + modifierId + " is not available for '" + article.getName() + "'");
            }
            int chosen = chosenPerGroup.merge(group.getId(), 1, Integer::sum);
            if (chosen > 1 && !group.isMultiSelect()) {
                throw new OrderRejectedException(
                        "Only one choice allowed in '" + group.getName() + "' for '" + article.getName() + "'");
            }
        }
    }

    private void createTickets(CustomerOrder order, int submissionNo, TicketKind kind, Map<OrderItem, Long> routed) {
        List<RoutedItem> items = routed.entrySet().stream()
                .map(e -> new RoutedItem(e.getKey().getId(), e.getValue()))
                .toList();
        publish(order, submissionNo, kind, tickets.createTickets(order.getId(), submissionNo, kind, items));
    }

    private void publish(CustomerOrder order, int submissionNo, TicketKind kind, List<TicketSummary> created) {
        events.publishEvent(new OrderSubmitted(order.getId(), submissionNo, kind,
                created.stream().map(TicketSummary::id).toList(),
                created.stream().map(TicketSummary::stationId)
                        .collect(Collectors.toCollection(java.util.LinkedHashSet::new))));
    }

    private OrderView view(CustomerOrder o) {
        return new OrderView(o.getId(), o.getDiningTableId(), o.getWaiterId(), o.getStatus(), o.getCreatedAt(),
                o.getSubmittedAt(), o.getNote(),
                o.getItems().stream().map(OrderView.ItemView::of).toList(),
                tickets.ticketsOfOrder(o.getId()),
                payments.findAllByOrderIdOrderById(o.getId()).stream().map(OrderPayment::toView).toList());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
