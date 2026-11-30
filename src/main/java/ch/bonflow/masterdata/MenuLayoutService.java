package ch.bonflow.masterdata;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Free arrangement of the articles for the app, per device type. A custom layout is a tree of
 * folders; every folder is a grid whose slots hold an article (the same article may appear in
 * several folders) or a subfolder.
 */
@Service
public class MenuLayoutService {

    static final int MIN_COLUMNS = 2;
    static final int MAX_COLUMNS = 8;
    /** Upper bound for a slot position, so a typo cannot create a huge grid. */
    static final int MIN_ROW_HEIGHT = 40;
    static final int MAX_ROW_HEIGHT = 140;
    static final int MAX_POSITION = 400;
    /** Name of the folder that collects articles nobody arranged yet (only in the app, never stored). */
    public static final String UNPLACED_FOLDER = "Nicht eingeordnet";

    private final MenuLayoutRepository layouts;
    private final MenuFolderRepository folders;
    private final MenuSlotRepository slots;
    private final ArticleRepository articles;
    private final ArticleCategoryRepository categories;

    MenuLayoutService(MenuLayoutRepository layouts, MenuFolderRepository folders, MenuSlotRepository slots,
            ArticleRepository articles, ArticleCategoryRepository categories) {
        this.layouts = layouts;
        this.folders = folders;
        this.slots = slots;
        this.articles = articles;
        this.categories = categories;
    }

    @Transactional(readOnly = true)
    public MenuLayout layout(DeviceType deviceType) {
        return layouts.findByDeviceType(deviceType).orElseThrow();
    }

    /** Switching to {@link LayoutMode#CUSTOM} creates the empty root folder if there is none yet. */
    @Transactional
    public void setMode(DeviceType deviceType, LayoutMode mode) {
        layouts.findByDeviceType(deviceType).orElseThrow().setMode(mode);
        if (mode == LayoutMode.CUSTOM) {
            root(deviceType);
        }
    }

    @Transactional
    public void setColumns(DeviceType deviceType, int columns) {
        if (columns < MIN_COLUMNS || columns > MAX_COLUMNS) {
            throw new IllegalArgumentException("Spalten: " + MIN_COLUMNS + " bis " + MAX_COLUMNS);
        }
        MenuLayout layout = layouts.findByDeviceType(deviceType).orElseThrow();
        int old = layout.getColumns();
        layout.setColumns(columns);
        if (old != columns) {
            reflow(layout, old, columns);
        }
    }

    /**
     * Keeps every slot at its row and column when the number of columns changes. Slots whose column
     * no longer exists move, in reading order, to the first free places below the last row.
     */
    private void reflow(MenuLayout layout, int oldColumns, int newColumns) {
        Map<Long, List<MenuSlot>> byFolder = slots.findAllByLayout(layout).stream()
                .collect(Collectors.groupingBy(s -> s.getFolder().getId()));
        Map<MenuSlot, Integer> target = new java.util.LinkedHashMap<>();
        for (List<MenuSlot> inFolder : byFolder.values()) {
            List<MenuSlot> sorted = inFolder.stream().sorted(Comparator.comparingInt(MenuSlot::getPosition)).toList();
            java.util.Set<Integer> taken = new java.util.HashSet<>();
            List<MenuSlot> overflow = new ArrayList<>();
            int lastRow = 0;
            for (MenuSlot slot : sorted) {
                int row = slot.getPosition() / oldColumns;
                int column = slot.getPosition() % oldColumns;
                lastRow = Math.max(lastRow, row);
                if (column < newColumns) {
                    int position = row * newColumns + column;
                    target.put(slot, position);
                    taken.add(position);
                } else {
                    overflow.add(slot);
                }
            }
            int next = (lastRow + 1) * newColumns;
            for (MenuSlot slot : overflow) {
                while (taken.contains(next)) {
                    next++;
                }
                target.put(slot, next);
                taken.add(next++);
            }
        }
        // two steps, so that the unique (folder, position) is never violated half way
        target.keySet().forEach(s -> s.setPosition(s.getPosition() + 1_000_000));
        slots.flush();
        target.forEach(MenuSlot::setPosition);
        slots.flush();
    }

    @Transactional
    public void setRowHeight(DeviceType deviceType, int rowHeight) {
        if (rowHeight < MIN_ROW_HEIGHT || rowHeight > MAX_ROW_HEIGHT) {
            throw new IllegalArgumentException("Kachelhöhe: " + MIN_ROW_HEIGHT + " bis " + MAX_ROW_HEIGHT);
        }
        layouts.findByDeviceType(deviceType).orElseThrow().setRowHeight(rowHeight);
    }

    /**
     * Takes over the arrangement and the number of columns of another device type (which is then
     * switched to the custom layout). The tile height of the target stays.
     */
    @Transactional
    public void copyLayout(DeviceType from, DeviceType to) {
        if (from == to) {
            throw new IllegalArgumentException("Quelle und Ziel sind dasselbe Gerät.");
        }
        FolderSpec tree = tree(from);
        if (tree == null) {
            throw new IllegalArgumentException("Für " + from.label() + " gibt es noch keine Anordnung.");
        }
        replaceLayout(to, LayoutMode.CUSTOM, layout(from).getColumns(), tree);
    }

    /** The top folder of the layout; created on first use. */
    @Transactional
    public MenuFolder root(DeviceType deviceType) {
        MenuLayout layout = layout(deviceType);
        return folders.findByLayoutAndParentIsNull(layout)
                .orElseGet(() -> folders.save(new MenuFolder(layout, null, "Start", null)));
    }

    @Transactional(readOnly = true)
    public MenuFolder folder(long folderId) {
        return folders.findById(folderId).orElseThrow(() -> new IllegalArgumentException("Ordner existiert nicht mehr."));
    }

    @Transactional(readOnly = true)
    public List<MenuSlot> slots(long folderId) {
        return slots.findAllByFolderOrderByPosition(folder(folderId));
    }

    /**
     * A slot as the admin editor shows it. For an article {@code color} is its resolved colour; for a
     * folder {@code folderId}/{@code name} describe the subfolder.
     */
    public record SlotView(long slotId, int position, Long articleId, Long folderId, String name, String color,
            java.math.BigDecimal price) {
    }

    @Transactional(readOnly = true)
    public List<SlotView> slotViews(long folderId) {
        return slots.findAllByFolderOrderByPosition(folder(folderId)).stream().map(s -> {
            if (s.getChildFolder() != null) {
                MenuFolder f = s.getChildFolder();
                return new SlotView(s.getId(), s.getPosition(), null, f.getId(), f.getName(), f.getColor(), null);
            }
            Article a = s.getArticle();
            return new SlotView(s.getId(), s.getPosition(), a.getId(), null, a.getName(),
                    a.getColor() != null ? a.getColor() : colorOf(a.getCategory()), a.getPrice());
        }).toList();
    }

    /** Folders from the root down to the given one. */
    @Transactional(readOnly = true)
    public List<MenuFolder> path(long folderId) {
        List<MenuFolder> path = new ArrayList<>();
        for (MenuFolder f = folder(folderId); f != null; f = f.getParent()) {
            path.add(0, f);
        }
        return path;
    }

    /** Active articles that are in no slot of the layout. */
    @Transactional(readOnly = true)
    public List<Article> unplacedArticles(DeviceType deviceType) {
        var placed = slots.findAllByLayout(layout(deviceType)).stream()
                .filter(s -> s.getArticle() != null).map(s -> s.getArticle().getId())
                .collect(Collectors.toSet());
        return articles.findAll().stream().filter(Article::isActive).filter(a -> !placed.contains(a.getId()))
                .sorted(Comparator.comparing(Article::getName)).toList();
    }

    /** How often each active article is placed in the layout (articles without a slot are missing). */
    @Transactional(readOnly = true)
    public Map<Long, Long> placementCounts(DeviceType deviceType) {
        return slots.findAllByLayout(layout(deviceType)).stream().filter(s -> s.getArticle() != null)
                .collect(Collectors.groupingBy(s -> s.getArticle().getId(), Collectors.counting()));
    }

    /** Puts an article into a free slot; an article already in that slot is replaced. */
    @Transactional
    public void placeArticle(long folderId, int position, long articleId) {
        MenuFolder folder = folder(folderId);
        checkPosition(position);
        Article article = articles.findById(articleId).filter(Article::isActive)
                .orElseThrow(() -> new IllegalArgumentException("Artikel existiert nicht oder ist nicht aktiv."));
        var occupant = slots.findByFolderAndPosition(folder, position);
        if (occupant.isPresent()) {
            if (occupant.get().getChildFolder() != null) {
                throw new IllegalArgumentException("Platz belegt: dort liegt ein Ordner.");
            }
            slots.delete(occupant.get());
            slots.flush();
        }
        slots.save(new MenuSlot(folder, position, article, null));
    }

    /**
     * Moves a slot (article or folder) to another place, also into another folder. If the target is
     * occupied the two swap places.
     */
    @Transactional
    public void moveSlot(long slotId, long targetFolderId, int position) {
        MenuSlot slot = slots.findById(slotId).orElseThrow(() -> new IllegalArgumentException("Platz existiert nicht mehr."));
        MenuFolder target = folder(targetFolderId);
        checkPosition(position);
        MenuFolder source = slot.getFolder();
        if (!source.getLayout().equals(target.getLayout())) {
            throw new IllegalArgumentException("Nur innerhalb desselben Geräte-Layouts.");
        }
        if (source.equals(target) && slot.getPosition() == position) {
            return;
        }
        if (slot.getChildFolder() != null && isSameOrInside(target, slot.getChildFolder())) {
            throw new IllegalArgumentException("Ein Ordner kann nicht in sich selbst liegen.");
        }
        int sourcePosition = slot.getPosition();
        var occupant = slots.findByFolderAndPosition(target, position);
        if (occupant.isPresent()) {
            MenuSlot other = occupant.get();
            if (other.getChildFolder() != null && isSameOrInside(source, other.getChildFolder())) {
                throw new IllegalArgumentException("Ein Ordner kann nicht in sich selbst liegen.");
            }
            other.setPosition(Integer.MAX_VALUE); // parking place while swapping (unique per folder)
            slots.flush();
            slot.setFolder(target);
            slot.setPosition(position);
            slots.flush();
            other.setFolder(source);
            other.setPosition(sourcePosition);
        } else {
            slot.setFolder(target);
            slot.setPosition(position);
        }
        slots.flush();
    }

    /**
     * Moves several slots at once to the first free places of the target folder, starting at
     * {@code startPosition}, in the order they have now (by folder, then position).
     */
    @Transactional
    public void moveSlots(List<Long> slotIds, long targetFolderId, int startPosition) {
        MenuFolder target = folder(targetFolderId);
        List<MenuSlot> selected = slotIds.stream()
                .map(id -> slots.findById(id).orElseThrow(() -> new IllegalArgumentException("Platz existiert nicht mehr.")))
                .sorted(Comparator.comparing((MenuSlot s) -> s.getFolder().getId()).thenComparingInt(MenuSlot::getPosition))
                .toList();
        int position = Math.max(0, startPosition);
        for (MenuSlot slot : selected) {
            while (slots.findByFolderAndPosition(target, position).isPresent()
                    && !slots.findByFolderAndPosition(target, position).get().equals(slot)) {
                position++;
            }
            moveSlot(slot.getId(), targetFolderId, position);
            position++;
        }
    }

    /** Removes several slots; slots inside a folder that is removed with them are skipped. */
    @Transactional
    public void removeSlots(List<Long> slotIds) {
        List<MenuSlot> selected = slotIds.stream().map(id -> slots.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Platz existiert nicht mehr."))).toList();
        java.util.Set<Long> removedFolders = selected.stream().filter(s -> s.getChildFolder() != null)
                .map(s -> s.getChildFolder().getId()).collect(Collectors.toSet());
        for (MenuSlot slot : selected) {
            boolean inside = false;
            for (MenuFolder f = slot.getFolder(); f != null; f = f.getParent()) {
                if (removedFolders.contains(f.getId())) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                removeSlot(slot.getId());
            }
        }
    }

    /** Empties a slot; for a folder slot the folder and everything in it is removed. */
    @Transactional
    public void removeSlot(long slotId) {
        MenuSlot slot = slots.findById(slotId).orElseThrow(() -> new IllegalArgumentException("Platz existiert nicht mehr."));
        MenuFolder child = slot.getChildFolder();
        slots.delete(slot);
        slots.flush();
        if (child != null) {
            folders.delete(child); // subfolders and their slots go with it (cascade in the database)
            folders.flush();
        }
    }

    /** Creates a subfolder in a free slot. */
    @Transactional
    public MenuFolder createFolder(long parentFolderId, int position, String name, String color) {
        MenuFolder parent = folder(parentFolderId);
        checkPosition(position);
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name erforderlich");
        }
        if (slots.findByFolderAndPosition(parent, position).isPresent()) {
            throw new IllegalArgumentException("Platz belegt.");
        }
        MenuFolder created = folders.save(new MenuFolder(parent.getLayout(), parent, name.trim(), color));
        slots.save(new MenuSlot(parent, position, null, created));
        return created;
    }

    @Transactional
    public void updateFolder(long folderId, String name, String color) {
        MenuFolder folder = folder(folderId);
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name erforderlich");
        }
        folder.setName(name.trim());
        folder.setColor(color);
    }

    /**
     * Starting point for a custom layout: replaces the content of the root folder by one folder per
     * category (subcategories as subfolders), articles alphabetically inside.
     */
    @Transactional
    public void generateFromCategories(DeviceType deviceType) {
        MenuFolder root = root(deviceType);
        for (MenuSlot slot : slots.findAllByFolderOrderByPosition(root)) {
            removeSlot(slot.getId());
        }
        List<ArticleCategory> all = categories.findAll();
        Map<Long, List<ArticleCategory>> children = new HashMap<>();
        for (ArticleCategory c : all) {
            children.computeIfAbsent(c.getParent() == null ? null : c.getParent().getId(), k -> new ArrayList<>())
                    .add(c);
        }
        Map<Long, List<Article>> byCategory = articles.findAll().stream().filter(Article::isActive)
                .sorted(Comparator.comparing(Article::getName))
                .collect(Collectors.groupingBy(a -> a.getCategory().getId()));
        fill(root, null, children, byCategory);
    }

    private void fill(MenuFolder folder, ArticleCategory category, Map<Long, List<ArticleCategory>> children,
            Map<Long, List<Article>> byCategory) {
        int position = 0;
        Long key = category == null ? null : category.getId();
        List<ArticleCategory> subs = children.getOrDefault(key, List.of()).stream()
                .sorted(Comparator.comparingInt(ArticleCategory::getSortOrder).thenComparing(ArticleCategory::getName))
                .filter(c -> hasArticles(c, children, byCategory)).toList();
        for (ArticleCategory sub : subs) {
            MenuFolder created = folders.save(new MenuFolder(folder.getLayout(), folder, sub.getName(), colorOf(sub)));
            slots.save(new MenuSlot(folder, position++, null, created));
            fill(created, sub, children, byCategory);
        }
        if (category != null) {
            for (Article article : byCategory.getOrDefault(category.getId(), List.of())) {
                slots.save(new MenuSlot(folder, position++, article, null));
            }
        }
    }

    private static boolean hasArticles(ArticleCategory category, Map<Long, List<ArticleCategory>> children,
            Map<Long, List<Article>> byCategory) {
        return !byCategory.getOrDefault(category.getId(), List.of()).isEmpty()
                || children.getOrDefault(category.getId(), List.of()).stream()
                        .anyMatch(c -> hasArticles(c, children, byCategory));
    }

    static String colorOf(ArticleCategory category) {
        for (ArticleCategory c = category; c != null; c = c.getParent()) {
            if (c.getColor() != null) {
                return c.getColor();
            }
        }
        return null;
    }

    /** A folder with its content, detached from the database (used by export and import). */
    public record FolderSpec(String name, String color, List<SlotSpec> slots) {
    }

    /** Exactly one of {@code article} and {@code folder} is set. */
    public record SlotSpec(int position, Article article, FolderSpec folder) {
    }

    /** The whole tree of a layout, or null if no folder exists yet. */
    @Transactional(readOnly = true)
    public FolderSpec tree(DeviceType deviceType) {
        MenuLayout layout = layout(deviceType);
        var root = folders.findByLayoutAndParentIsNull(layout);
        if (root.isEmpty()) {
            return null;
        }
        Map<Long, List<MenuSlot>> slotsOf = slots.findAllByLayout(layout).stream()
                .collect(Collectors.groupingBy(s -> s.getFolder().getId()));
        return spec(root.get(), slotsOf);
    }

    private FolderSpec spec(MenuFolder folder, Map<Long, List<MenuSlot>> slotsOf) {
        List<SlotSpec> specs = slotsOf.getOrDefault(folder.getId(), List.of()).stream()
                .sorted(Comparator.comparingInt(MenuSlot::getPosition))
                .map(s -> s.getChildFolder() != null
                        ? new SlotSpec(s.getPosition(), null, spec(s.getChildFolder(), slotsOf))
                        : new SlotSpec(s.getPosition(), s.getArticle(), null))
                .toList();
        return new FolderSpec(folder.getName(), folder.getColor(), specs);
    }

    /**
     * Replaces mode, columns and (if {@code root} is given) the whole arrangement of a device type.
     * Without a root the existing folders are kept.
     */
    @Transactional
    public void replaceLayout(DeviceType deviceType, LayoutMode mode, int columns, FolderSpec root) {
        setColumns(deviceType, columns);
        layouts.findByDeviceType(deviceType).orElseThrow().setMode(mode);
        if (root == null) {
            return;
        }
        MenuFolder top = root(deviceType);
        for (MenuSlot slot : slots.findAllByFolderOrderByPosition(top)) {
            removeSlot(slot.getId());
        }
        top.setName(root.name());
        top.setColor(root.color());
        build(top, root);
    }

    private void build(MenuFolder folder, FolderSpec spec) {
        for (SlotSpec slot : spec.slots()) {
            checkPosition(slot.position());
            if (slot.folder() != null) {
                MenuFolder created = folders.save(new MenuFolder(folder.getLayout(), folder, slot.folder().name(),
                        slot.folder().color()));
                slots.save(new MenuSlot(folder, slot.position(), null, created));
                build(created, slot.folder());
            } else {
                slots.save(new MenuSlot(folder, slot.position(), slot.article(), null));
            }
        }
    }

    /** The layouts as the app receives them; a folder tree only for custom layouts. */
    @Transactional(readOnly = true)
    public List<MasterDataSnapshot.LayoutDto> snapshot() {
        List<MasterDataSnapshot.LayoutDto> result = new ArrayList<>();
        for (MenuLayout layout : layouts.findAll().stream()
                .sorted(Comparator.comparing(MenuLayout::getDeviceType)).toList()) {
            MasterDataSnapshot.FolderDto root = null;
            if (layout.getMode() == LayoutMode.CUSTOM) {
                var rootFolder = folders.findByLayoutAndParentIsNull(layout);
                if (rootFolder.isPresent()) {
                    Map<Long, List<MenuSlot>> slotsOf = slots.findAllByLayout(layout).stream()
                            .collect(Collectors.groupingBy(s -> s.getFolder().getId()));
                    root = withUnplaced(folderDto(rootFolder.get(), slotsOf), layout);
                }
            }
            result.add(new MasterDataSnapshot.LayoutDto(layout.getDeviceType().name(), layout.getMode().name(),
                    layout.getColumns(), layout.getRowHeight(), root));
        }
        return result;
    }

    /**
     * Articles that are in no folder would be invisible in the app, so they are collected in an extra
     * folder at the start of a new row below the last slot of the root.
     */
    private MasterDataSnapshot.FolderDto withUnplaced(MasterDataSnapshot.FolderDto root, MenuLayout layout) {
        var placed = slots.findAllByLayout(layout).stream().filter(s -> s.getArticle() != null)
                .map(s -> s.getArticle().getId()).collect(Collectors.toSet());
        List<MasterDataSnapshot.SlotDto> loose = new ArrayList<>();
        int position = 0;
        for (Article article : articles.findAll().stream().filter(Article::isActive)
                .filter(a -> !placed.contains(a.getId())).sorted(Comparator.comparing(Article::getName)).toList()) {
            loose.add(new MasterDataSnapshot.SlotDto(position++, article.getId(), null));
        }
        if (loose.isEmpty()) {
            return root;
        }
        int last = root.slots().stream().mapToInt(MasterDataSnapshot.SlotDto::position).max().orElse(-1);
        int at = last < 0 ? 0 : (last / layout.getColumns() + 1) * layout.getColumns();
        List<MasterDataSnapshot.SlotDto> all = new ArrayList<>(root.slots());
        all.add(new MasterDataSnapshot.SlotDto(at, null,
                new MasterDataSnapshot.FolderDto(-layout.getId(), UNPLACED_FOLDER, null, loose)));
        return new MasterDataSnapshot.FolderDto(root.id(), root.name(), root.color(), all);
    }

    private MasterDataSnapshot.FolderDto folderDto(MenuFolder folder, Map<Long, List<MenuSlot>> slotsOf) {
        List<MasterDataSnapshot.SlotDto> dtos = new ArrayList<>();
        for (MenuSlot slot : slotsOf.getOrDefault(folder.getId(), List.of()).stream()
                .sorted(Comparator.comparingInt(MenuSlot::getPosition)).toList()) {
            if (slot.getChildFolder() != null) {
                dtos.add(new MasterDataSnapshot.SlotDto(slot.getPosition(), null,
                        folderDto(slot.getChildFolder(), slotsOf)));
            } else if (slot.getArticle().isActive()) {
                dtos.add(new MasterDataSnapshot.SlotDto(slot.getPosition(), slot.getArticle().getId(), null));
            }
        }
        return new MasterDataSnapshot.FolderDto(folder.getId(), folder.getName(), folder.getColor(), dtos);
    }

    private static void checkPosition(int position) {
        if (position < 0 || position > MAX_POSITION) {
            throw new IllegalArgumentException("Ungültiger Platz " + position);
        }
    }

    private static boolean isSameOrInside(MenuFolder folder, MenuFolder ancestor) {
        for (MenuFolder f = folder; f != null; f = f.getParent()) {
            if (f.equals(ancestor)) {
                return true;
            }
        }
        return false;
    }
}
