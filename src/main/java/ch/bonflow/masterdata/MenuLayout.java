package ch.bonflow.masterdata;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/** The menu arrangement of one device type. */
@Entity
@Table(name = "menu_layout")
public class MenuLayout extends AbstractEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "device_type", nullable = false, unique = true, length = 20)
    private DeviceType deviceType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LayoutMode mode = LayoutMode.ALPHABETICAL;

    /** Tiles per row of every folder. */
    @Column(nullable = false)
    private int columns = 3;

    /** Height of a tile in the app (dp). */
    @Column(name = "row_height", nullable = false)
    private int rowHeight = 60;

    public int getRowHeight() {
        return rowHeight;
    }

    public void setRowHeight(int rowHeight) {
        this.rowHeight = rowHeight;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public LayoutMode getMode() {
        return mode;
    }

    public void setMode(LayoutMode mode) {
        this.mode = mode;
    }

    public int getColumns() {
        return columns;
    }

    public void setColumns(int columns) {
        this.columns = columns;
    }
}
