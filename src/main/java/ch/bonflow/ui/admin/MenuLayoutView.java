package ch.bonflow.ui.admin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import ch.bonflow.masterdata.Article;
import ch.bonflow.masterdata.ArticleRepository;
import ch.bonflow.masterdata.DeviceType;
import ch.bonflow.masterdata.LayoutMode;
import ch.bonflow.masterdata.MenuFolder;
import ch.bonflow.masterdata.MenuLayout;
import ch.bonflow.masterdata.MenuLayoutService;
import ch.bonflow.masterdata.MenuLayoutService.FolderSpec;
import ch.bonflow.masterdata.MenuLayoutService.SlotView;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.dnd.DragSource;
import com.vaadin.flow.component.dnd.DropTarget;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.Tabs;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.RolesAllowed;

/**
 * Arranges the menu of the app per device type: either the standard alphabetical menu or a custom
 * layout of folders and slots. Articles are dragged from the list on the left into the slots, slots
 * are dragged to other places (occupied places swap) and onto folders or the path on top to move
 * them into another folder.
 */
@Route(value = "admin/menu-layout", layout = AdminLayout.class)
@PageTitle("Karte in der App | BonFlow Admin")
@RolesAllowed({"ADMIN", "MANAGER"})
public class MenuLayoutView extends VerticalLayout {

    private static final String ARTICLE = "A:";
    private static final String SLOT = "S:";
    private static final String NEUTRAL = "#546E7A";

    private final MenuLayoutService service;
    private final ArticleRepository articles;

    private final Tabs tabs = new Tabs();
    private final RadioButtonGroup<LayoutMode> mode = new RadioButtonGroup<>();
    private final IntegerField columns = new IntegerField("Spalten");
    private final Button generate = new Button("Aus Kategorien erzeugen", VaadinIcon.MAGIC.create());
    private final Div editor = new Div();
    private final Div path = new Div();
    private final Div grid = new Div();
    private final Div palette = new Div();
    private final TextField search = new TextField();
    private final Checkbox onlyUnplaced = new Checkbox("Nur nicht eingeordnete");
    private final IntegerField rowHeight = new IntegerField("Kachelhöhe (dp)");
    private final Checkbox preview = new Checkbox("Vorschau wie in der App");
    private final Checkbox multi = new Checkbox("Mehrfachauswahl");
    private final Button undo = new Button("Rückgängig", VaadinIcon.ARROW_BACKWARD.create());
    private final Button copy = new Button("Anordnung kopieren", VaadinIcon.COPY.create());
    private final Button moveMarked = new Button("Hierher verschieben", VaadinIcon.ARROW_RIGHT.create());
    private final Button removeMarked = new Button("Entfernen", VaadinIcon.TRASH.create());
    private final Span markedInfo = new Span();
    private final Set<Long> marked = new LinkedHashSet<>();

    /** State before a change, to take it back: the tree, the settings and where the editor was. */
    private record Snapshot(FolderSpec tree, LayoutMode mode, int columns, List<String> folderPath) {
    }

    private static final int UNDO_LIMIT = 20;
    private final Map<DeviceType, Deque<Snapshot>> undoStacks = new EnumMap<>(DeviceType.class);

    /** What is picked for placing by tapping (works without drag and drop): {@code A:<id>} or {@code S:<id>}. */
    private String selection;
    private DeviceType device = DeviceType.PHONE;
    private long folderId;
    private boolean loading;

    public MenuLayoutView(MenuLayoutService service, ArticleRepository articles,
            ch.bonflow.masterdata.MasterDataTransferService transfer) {
        this.service = service;
        this.articles = articles;
        setSizeFull();

        for (DeviceType type : DeviceType.values()) {
            tabs.add(new Tab(type.label()));
        }
        tabs.addSelectedChangeListener(e -> {
            device = DeviceType.values()[tabs.getSelectedIndex()];
            reload();
        });

        mode.setItems(LayoutMode.values());
        mode.setItemLabelGenerator(LayoutMode::label);
        mode.addValueChangeListener(e -> {
            if (!loading && e.getValue() != null) {
                run(() -> service.setMode(device, e.getValue()));
                reload();
            }
        });
        columns.setMin(2);
        columns.setMax(8);
        columns.setStepButtonsVisible(true);
        columns.setWidth("8rem");
        columns.addValueChangeListener(e -> {
            if (!loading && e.getValue() != null) {
                run(() -> service.setColumns(device, e.getValue()));
                renderGrid();
            }
        });
        generate.addClickListener(e -> confirmGenerate());
        rowHeight.setMin(40);
        rowHeight.setMax(140);
        rowHeight.setStep(4);
        rowHeight.setStepButtonsVisible(true);
        rowHeight.setWidth("9rem");
        rowHeight.addValueChangeListener(e -> {
            if (!loading && e.getValue() != null) {
                run(() -> service.setRowHeight(device, e.getValue()));
                renderGrid();
            }
        });
        preview.addValueChangeListener(e -> renderGrid());
        multi.addValueChangeListener(e -> {
            selection = null;
            if (!e.getValue()) {
                marked.clear();
            }
            render();
        });
        undo.addClickListener(e -> undo());
        undo.setEnabled(false);
        copy.addClickListener(e -> confirmCopy());
        moveMarked.addClickListener(e -> moveMarkedHere(null));
        removeMarked.addClickListener(e -> removeMarked());

        Button transferButton = new Button("Import / Export", VaadinIcon.EXCHANGE.create(),
                e -> new TransferDialog(transfer, List.of(ch.bonflow.masterdata.TransferSection.LAYOUTS),
                        this::reload).open());
        HorizontalLayout toolbar = new HorizontalLayout(mode, columns, rowHeight, generate, copy, transferButton);
        toolbar.setDefaultVerticalComponentAlignment(Alignment.END);
        toolbar.setWrap(true);
        HorizontalLayout tools = new HorizontalLayout(undo, preview, multi, moveMarked, removeMarked, markedInfo);
        tools.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        tools.setWrap(true);

        path.getStyle().set("display", "flex").set("flex-wrap", "wrap").set("gap", "0.25rem")
                .set("align-items", "center");
        grid.getStyle().set("display", "grid").set("gap", "4px");

        search.setPlaceholder("Artikel suchen");
        search.setClearButtonVisible(true);
        search.setValueChangeMode(com.vaadin.flow.data.value.ValueChangeMode.LAZY);
        search.addValueChangeListener(e -> renderPalette());
        onlyUnplaced.addValueChangeListener(e -> renderPalette());
        palette.getStyle().set("overflow-y", "auto").set("max-height", "65vh").set("display", "flex")
                .set("flex-direction", "column").set("gap", "4px");
        VerticalLayout left = new VerticalLayout(new Span("Artikel (in einen Platz ziehen)"), search, onlyUnplaced,
                palette);
        left.setPadding(false);
        left.setWidth("18rem");
        left.getStyle().set("flex-shrink", "0");

        VerticalLayout right = new VerticalLayout(tools, path, grid,
                new Paragraph("Artikel aus der Liste auf einen Platz ziehen, oder (z.B. auf dem Tablet) erst den Artikel "
                        + "oder einen Platz antippen und dann das Ziel. Plätze lassen sich "
                        + "verschieben (belegte tauschen), auf einen Ordner oder in den Pfad oben ziehen verschiebt "
                        + "sie dorthin. Leere Plätze dienen als Abstand; ein Klick auf einen leeren Platz legt "
                        + "einen Ordner an (wenn nichts gewählt ist). Artikel ohne Platz (●) erscheinen in der App im Ordner "
                        + "«Nicht eingeordnet»; ×2 heisst: mehrfach angeordnet."));
        right.setPadding(false);
        right.setSizeFull();
        HorizontalLayout body = new HorizontalLayout(left, right);
        body.setSizeFull();
        body.setAlignItems(Alignment.START);
        editor.setSizeFull();
        editor.add(body);

        add(new H2("Karte in der App"), new Paragraph("Pro Gerätetyp: entweder alle Artikel nach Kategorie und "
                + "alphabetisch (Standard) oder frei angeordnet. Die App erkennt Smartphone und Tablet an der "
                + "Bildschirmgrösse."), tabs, toolbar, editor);
        reload();
    }

    private void reload() {
        selection = null;
        marked.clear();
        MenuLayout layout = service.layout(device);
        loading = true;
        mode.setValue(layout.getMode());
        columns.setValue(layout.getColumns());
        rowHeight.setValue(layout.getRowHeight());
        loading = false;
        boolean custom = layout.getMode() == LayoutMode.CUSTOM;
        columns.setVisible(custom);
        rowHeight.setVisible(custom);
        copy.setVisible(custom);
        updateUndo();
        generate.setVisible(custom);
        editor.setVisible(custom);
        if (custom) {
            folderId = service.root(device).getId();
            render();
        }
    }

    private void render() {
        boolean any = multi.getValue();
        moveMarked.setVisible(any);
        removeMarked.setVisible(any);
        markedInfo.setVisible(any);
        markedInfo.setText(marked.size() + " markiert");
        moveMarked.setEnabled(!marked.isEmpty());
        removeMarked.setEnabled(!marked.isEmpty());
        renderPath();
        renderGrid();
        renderPalette();
    }

    private void renderPath() {
        path.removeAll();
        List<MenuFolder> folders = service.path(folderId);
        for (int i = 0; i < folders.size(); i++) {
            MenuFolder f = folders.get(i);
            long id = f.getId();
            Button crumb = new Button(f.getName(), i == 0 ? VaadinIcon.HOME.create() : VaadinIcon.FOLDER_OPEN.create(),
                    e -> open(id));
            crumb.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
            if (id == folderId) {
                crumb.getStyle().set("font-weight", "700");
            }
            acceptDrops(crumb, id);
            path.add(crumb);
            if (i < folders.size() - 1) {
                path.add(new Span("›"));
            }
        }
        if (folders.size() > 1) {
            Button edit = new Button("Ordner bearbeiten", VaadinIcon.EDIT.create(),
                    e -> editFolder(folders.get(folders.size() - 1)));
            edit.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            path.add(edit);
        }
    }

    private void open(long id) {
        selection = null;
        folderId = id;
        render();
    }

    private void renderGrid() {
        grid.removeAll();
        int cols = service.layout(device).getColumns();
        grid.getStyle().set("grid-template-columns", "repeat(" + cols + ", minmax(0, 1fr))");
        if (preview.getValue()) {
            grid.getStyle().set("gap", "0").set("width", device == DeviceType.PHONE ? "390px" : "960px")
                    .set("max-width", "100%").set("grid-auto-rows", service.layout(device).getRowHeight() + "px");
        } else {
            grid.getStyle().set("gap", "4px").remove("width");
            grid.getStyle().remove("max-width");
            grid.getStyle().remove("grid-auto-rows");
        }
        Map<Integer, SlotView> byPosition = service.slotViews(folderId).stream()
                .collect(Collectors.toMap(SlotView::position, s -> s));
        int last = byPosition.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1);
        // always one empty row below the last used one, at least three rows
        int rows = Math.max(3, last / cols + 2);
        for (int position = 0; position < rows * cols; position++) {
            grid.add(cell(position, byPosition.get(position)));
        }
    }

    private Component cell(int position, SlotView slot) {
        Div cell = new Div();
        boolean preview = this.preview.getValue();
        cell.getStyle().set("min-height", preview ? "0" : "4rem").set("border-radius", preview ? "0" : "4px").set("box-sizing", "border-box")
                .set("overflow", "hidden").set("position", "relative");
        if (slot == null) {
            cell.getStyle().set("border", "1px dashed var(--lumo-contrast-30pct)").set("cursor", "pointer")
                    .set("display", "flex").set("align-items", "center").set("justify-content", "center")
                    .set("color", "var(--lumo-contrast-40pct)");
            cell.add(VaadinIcon.PLUS.create());
            cell.addClickListener(e -> tapCell(position, null));
        } else {
            boolean isFolder = slot.folderId() != null;
            cell.getStyle().set("background", slot.color() != null ? slot.color() : NEUTRAL).set("color", "white")
                    .set("display", "flex").set("align-items", "center").set("justify-content", "center")
                    .set("text-align", "center").set("padding", "0.25rem").set("cursor", "grab")
                    .set("font-weight", "600").set("font-size", "var(--lumo-font-size-s)");
            Div label = new Div();
            if (isFolder) {
                label.add(VaadinIcon.FOLDER.create(), new Span(" " + slot.name()));
                cell.addDoubleClickListener(e -> open(slot.folderId()));
                cell.getElement().setProperty("title", "Doppelklick öffnet den Ordner");
            } else {
                label.setText(slot.name());
                if (preview && slot.price() != null) {
                    Div price = new Div(new Span(slot.price().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
                    price.getStyle().set("font-weight", "400").set("font-size", "var(--lumo-font-size-xs)");
                    label.add(price);
                }
            }
            if (preview) {
                label.getStyle().set("overflow", "hidden").set("max-height", "100%");
            }
            cell.add(label);
            Button remove = new Button(VaadinIcon.CLOSE_SMALL.create(), e -> remove(slot));
            remove.addThemeVariants(ButtonVariant.LUMO_TERTIARY_INLINE, ButtonVariant.LUMO_SMALL);
            remove.getStyle().set("position", "absolute").set("top", "0").set("right", "0").set("color", "white");
            remove.setAriaLabel("Entfernen");
            keepClickLocal(remove);
            cell.add(remove);
            if (isFolder) {
                Button enter = new Button(VaadinIcon.ANGLE_RIGHT.create(), e -> open(slot.folderId()));
                enter.addThemeVariants(ButtonVariant.LUMO_TERTIARY_INLINE, ButtonVariant.LUMO_SMALL);
                enter.getStyle().set("position", "absolute").set("bottom", "0").set("right", "0")
                        .set("color", "white");
                enter.setAriaLabel("Ordner öffnen");
                keepClickLocal(enter);
                cell.add(enter);
            }
            cell.addClickListener(e -> tapCell(position, slot));
            if (marked.contains(slot.slotId())) {
                cell.getStyle().set("outline", "4px solid #FFC107").set("outline-offset", "-4px");
            } else if ((SLOT + slot.slotId()).equals(selection)) {
                cell.getStyle().set("outline", "4px solid var(--lumo-primary-color)").set("outline-offset", "-4px");
            }
            DragSource.create(cell).setDragData(SLOT + slot.slotId());
        }
        DropTarget<Div> target = DropTarget.create(cell);
        target.addDropListener(e -> e.getDragData().ifPresent(data -> {
            String text = String.valueOf(data);
            if (slot != null && slot.folderId() != null && text.startsWith(SLOT)
                    && Long.parseLong(text.substring(SLOT.length())) != slot.slotId()) {
                dropIntoFolder(text, slot.folderId());
            } else if (slot != null && slot.folderId() != null && text.startsWith(ARTICLE)) {
                dropIntoFolder(text, slot.folderId());
            } else {
                drop(text, folderId, position);
            }
        }));
        return cell;
    }

    /** A click on a button inside a tile must not also count as a tap on the tile. */
    private static void keepClickLocal(Button button) {
        button.getElement().executeJs("this.addEventListener('click', e => e.stopPropagation())");
    }

    /**
     * Tapping instead of dragging: with something picked (an article of the list or another slot) the tapped
     * place is the target, otherwise an empty place creates a folder and an occupied one is picked.
     */
    private void tapCell(int position, SlotView slot) {
        if (multi.getValue()) {
            if (slot != null) {
                if (!marked.remove(slot.slotId())) {
                    marked.add(slot.slotId());
                }
                render();
            } else if (!marked.isEmpty()) {
                moveMarkedHere(position);
            }
            return;
        }
        if (selection == null) {
            if (slot == null) {
                createFolder(position);
            } else {
                selection = SLOT + slot.slotId();
                renderGrid();
            }
            return;
        }
        String picked = selection;
        selection = null;
        if (slot != null && (SLOT + slot.slotId()).equals(picked)) {
            renderGrid(); // tapping the picked slot again cancels
            renderPalette();
            return;
        }
        if (slot != null && slot.folderId() != null) {
            dropIntoFolder(picked, slot.folderId());
        } else {
            drop(picked, folderId, position);
        }
    }

    /** Drop on a folder tile or on a crumb of the path: goes into the first free slot of that folder. */
    private void dropIntoFolder(String data, long targetFolder) {
        Set<Integer> used = service.slotViews(targetFolder).stream().map(SlotView::position)
                .collect(Collectors.toCollection(HashSet::new));
        int free = 0;
        while (used.contains(free)) {
            free++;
        }
        drop(data, targetFolder, free);
    }

    private void acceptDrops(Component component, long targetFolder) {
        DropTarget.create(component).addDropListener(
                e -> e.getDragData().ifPresent(data -> dropIntoFolder(String.valueOf(data), targetFolder)));
    }

    private void drop(String data, long targetFolder, int position) {
        selection = null;
        run(() -> {
            if (data.startsWith(ARTICLE)) {
                service.placeArticle(targetFolder, position, Long.parseLong(data.substring(ARTICLE.length())));
            } else if (data.startsWith(SLOT)) {
                service.moveSlot(Long.parseLong(data.substring(SLOT.length())), targetFolder, position);
            }
        });
        render();
    }

    private void remove(SlotView slot) {
        if (slot.folderId() == null) {
            run(() -> service.removeSlot(slot.slotId()));
            render();
            return;
        }
        ConfirmDialog confirm = new ConfirmDialog();
        confirm.setHeader("Ordner löschen?");
        confirm.setText("Der Ordner «" + slot.name() + "» mit allem, was darin angeordnet ist, wird entfernt. "
                + "Die Artikel selbst bleiben bestehen.");
        confirm.setCancelable(true);
        confirm.setConfirmText("Löschen");
        confirm.addConfirmListener(e -> {
            run(() -> service.removeSlot(slot.slotId()));
            render();
        });
        confirm.open();
    }

    private void createFolder(int position) {
        folderDialog("Neuer Ordner", "", null, (name, color) -> {
            run(() -> service.createFolder(folderId, position, name, color));
            render();
        });
    }

    private void editFolder(MenuFolder folder) {
        folderDialog("Ordner bearbeiten", folder.getName(), folder.getColor(), (name, color) -> {
            run(() -> service.updateFolder(folder.getId(), name, color));
            render();
        });
    }

    private void folderDialog(String title, String name, String color,
            java.util.function.BiConsumer<String, String> onSave) {
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle(title);
        TextField nameField = new TextField("Name");
        nameField.setValue(name);
        ColorField colorField = new ColorField("Farbe");
        colorField.setValue(color);
        dialog.add(new VerticalLayout(nameField, colorField));
        Button save = new Button("Speichern", e -> {
            if (nameField.getValue().isBlank()) {
                nameField.setInvalid(true);
                nameField.setErrorMessage("Name erforderlich");
                return;
            }
            onSave.accept(nameField.getValue(), colorField.getValue());
            dialog.close();
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(new Button("Abbrechen", e -> dialog.close()), save);
        dialog.open();
        nameField.focus();
    }

    private void confirmGenerate() {
        ConfirmDialog confirm = new ConfirmDialog();
        confirm.setHeader("Aus Kategorien erzeugen?");
        confirm.setText("Die bestehende Anordnung dieses Gerätetyps wird ersetzt: ein Ordner pro Kategorie, "
                + "Unterkategorien als Unterordner, die Artikel alphabetisch darin.");
        confirm.setCancelable(true);
        confirm.setConfirmText("Ersetzen");
        confirm.addConfirmListener(e -> {
            run(() -> service.generateFromCategories(device));
            reload();
        });
        confirm.open();
    }

    private void renderPalette() {
        palette.removeAll();
        Map<Long, Long> placed = service.placementCounts(device);
        String needle = search.getValue() == null ? "" : search.getValue().trim().toLowerCase();
        List<Article> shown = articles.findAll().stream().filter(Article::isActive)
                .filter(a -> needle.isEmpty() || a.getName().toLowerCase().contains(needle))
                .filter(a -> !onlyUnplaced.getValue() || !placed.containsKey(a.getId()))
                .sorted(Comparator.comparing(Article::getName)).collect(Collectors.toCollection(ArrayList::new));
        for (Article article : shown) {
            long count = placed.getOrDefault(article.getId(), 0L);
            Div item = new Div();
            item.getStyle().set("padding", "0.35rem 0.5rem").set("border-radius", "4px").set("cursor", "grab")
                    .set("border-left", "6px solid "
                            + (article.getColor() != null ? article.getColor() : categoryColor(article)))
                    .set("background", "var(--lumo-contrast-5pct)")
                    .set("font-weight", count == 0 ? "700" : "400");
            if ((ARTICLE + article.getId()).equals(selection)) {
                item.getStyle().set("outline", "3px solid var(--lumo-primary-color)");
            }
            item.add(new Span(article.getName()));
            if (count == 0) {
                Span badge = new Span(" ●");
                badge.getElement().setProperty("title",
                        "Noch nicht eingeordnet: erscheint in der App im Ordner «Nicht eingeordnet»");
                badge.getStyle().set("color", "var(--lumo-primary-color)");
                item.add(badge);
            } else if (count > 1) {
                Span badge = new Span(" ×" + count);
                badge.getElement().setProperty("title", "Mehrfach angeordnet");
                badge.getStyle().set("color", "var(--lumo-secondary-text-color)");
                item.add(badge);
            }
            item.addClickListener(e -> {
                String data = ARTICLE + article.getId();
                selection = data.equals(selection) ? null : data;
                renderGrid();
                renderPalette();
            });
            DragSource.create(item).setDragData(ARTICLE + article.getId());
            palette.add(item);
        }
        if (shown.isEmpty()) {
            palette.add(new Span("Keine Artikel"));
        }
    }

    private static String categoryColor(Article article) {
        for (var c = article.getCategory(); c != null; c = c.getParent()) {
            if (c.getColor() != null) {
                return c.getColor();
            }
        }
        return NEUTRAL;
    }

    private void moveMarkedHere(Integer position) {
        List<Long> ids = List.copyOf(marked);
        int start = position != null ? position : 0;
        run(() -> service.moveSlots(ids, folderId, start));
        marked.clear();
        render();
    }

    private void removeMarked() {
        List<Long> ids = List.copyOf(marked);
        ConfirmDialog confirm = new ConfirmDialog();
        confirm.setHeader(ids.size() + " Plätze entfernen?");
        confirm.setText("Ordner werden mit allem, was darin angeordnet ist, entfernt. Die Artikel selbst bleiben bestehen.");
        confirm.setCancelable(true);
        confirm.setConfirmText("Entfernen");
        confirm.addConfirmListener(e -> {
            run(() -> service.removeSlots(ids));
            marked.clear();
            render();
        });
        confirm.open();
    }

    private void confirmCopy() {
        DeviceType other = device == DeviceType.PHONE ? DeviceType.TABLET : DeviceType.PHONE;
        ConfirmDialog confirm = new ConfirmDialog();
        confirm.setHeader("Anordnung von " + other.label() + " übernehmen?");
        confirm.setText("Die Anordnung und die Spaltenzahl von «" + other.label() + "» ersetzen die Anordnung von «"
                + device.label() + "». Die Kachelhöhe bleibt. Danach lässt sich alles anpassen; «Rückgängig» stellt den "
                + "alten Stand wieder her.");
        confirm.setCancelable(true);
        confirm.setConfirmText("Übernehmen");
        confirm.addConfirmListener(e -> {
            run(() -> service.copyLayout(other, device));
            reload();
        });
        confirm.open();
    }

    private Snapshot snapshot() {
        MenuLayout layout = service.layout(device);
        if (layout.getMode() != LayoutMode.CUSTOM) {
            return null;
        }
        FolderSpec tree = service.tree(device);
        if (tree == null) {
            return null;
        }
        List<String> names = service.path(folderId).stream().map(MenuFolder::getName).toList();
        return new Snapshot(tree, layout.getMode(), layout.getColumns(), names);
    }

    private void updateUndo() {
        Deque<Snapshot> stack = undoStacks.get(device);
        undo.setEnabled(stack != null && !stack.isEmpty());
    }

    private void undo() {
        Deque<Snapshot> stack = undoStacks.get(device);
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Snapshot before = stack.pop();
        run(() -> service.replaceLayout(device, before.mode(), before.columns(), before.tree()), false);
        long target = service.root(device).getId();
        for (int i = 1; i < before.folderPath().size(); i++) {
            String name = before.folderPath().get(i);
            long current = target;
            target = service.slotViews(current).stream()
                    .filter(v -> v.folderId() != null && name.equals(v.name())).map(SlotView::folderId).findFirst()
                    .orElse(current);
            if (target == current) {
                break;
            }
        }
        loading = true;
        columns.setValue(before.columns());
        loading = false;
        folderId = target;
        marked.clear();
        selection = null;
        updateUndo();
        render();
    }

    private void run(Runnable action) {
        run(action, true);
    }

    private void run(Runnable action, boolean remember) {
        Snapshot before = remember ? snapshot() : null;
        try {
            action.run();
            if (before != null) {
                Deque<Snapshot> stack = undoStacks.computeIfAbsent(device, d -> new ArrayDeque<>());
                stack.push(before);
                while (stack.size() > UNDO_LIMIT) {
                    stack.removeLast();
                }
                updateUndo();
            }
        } catch (IllegalArgumentException e) {
            Notification.show(e.getMessage(), 4000, Notification.Position.MIDDLE);
        }
    }
}
