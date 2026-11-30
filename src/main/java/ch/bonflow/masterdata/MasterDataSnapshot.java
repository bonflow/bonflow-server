package ch.bonflow.masterdata;

import java.math.BigDecimal;
import java.util.List;

/**
 * Everything the waiter app needs to take orders offline-capable: one consistent view of the
 * master data, containing only active tables and articles.
 */
public record MasterDataSnapshot(
        List<AreaDto> areas,
        List<TableDto> tables,
        List<StationDto> stations,
        List<CategoryDto> categories,
        List<ArticleDto> articles,
        List<ModifierGroupDto> modifierGroups,
        List<PaymentMethodDto> paymentMethods,
        List<LayoutDto> layouts,
        SettingsDto settings) {

    /** {@code color} is {@code #RRGGBB} or null. */
    public record AreaDto(long id, String name, String color) {
    }

    /** {@code color} is already resolved: the table's own, else its area's (may be null). */
    public record TableDto(long id, long areaId, String label, String color) {
    }

    public record StationDto(long id, String name) {
    }

    /** {@code color} is already resolved: the category's own, else the nearest parent's (may be null). */
    public record CategoryDto(long id, String name, int sortOrder, Long parentId, String color) {
    }

    /**
     * {@code stationId} is already resolved: article override, else the category's default (may be null).
     * {@code color} is already resolved: the article's own, else its category's (may be null).
     */
    public record ArticleDto(long id, String name, String shortName, long categoryId, BigDecimal price,
            Long stationId, List<Long> modifierGroupIds, boolean soldOut, String color) {
    }

    /** Active payment methods in display order; {@code cash} = the waiter enters the amount handed over. */
    public record PaymentMethodDto(long id, String name, boolean cash) {
    }

    /**
     * Arrangement of the menu for one device type; {@code rowHeight} is the tile height in dp ({@code PHONE}, {@code TABLET}). {@code mode} is
     * {@code ALPHABETICAL} (no {@code root}: the standard menu) or {@code CUSTOM}.
     */
    public record LayoutDto(String deviceType, String mode, int columns, int rowHeight, FolderDto root) {
    }

    /** A page of the grid; slots are sorted by position (row * columns + column), gaps are empty places. */
    public record FolderDto(long id, String name, String color, List<SlotDto> slots) {
    }

    /** Exactly one of {@code articleId} and {@code folder} is set. */
    public record SlotDto(int position, Long articleId, FolderDto folder) {
    }

    public record ModifierGroupDto(long id, String name, boolean multiSelect, List<ModifierDto> modifiers) {
    }

    public record ModifierDto(long id, String name) {
    }

    /** Venue wide settings the app has to follow. */
    public record SettingsDto(boolean coursesEnabled, boolean followUpEnabled, boolean completionEnabled,
            boolean categoryFoldersEnabled, boolean paymentEnabled) {
    }
}
