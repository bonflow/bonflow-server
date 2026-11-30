package ch.bonflow.masterdata;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** A page of the menu grid. The root folder of a layout has no parent. */
@Entity
@Table(name = "menu_folder")
public class MenuFolder extends AbstractEntity {

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "layout_id", nullable = false)
    private MenuLayout layout;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private MenuFolder parent;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 7)
    private String color;

    protected MenuFolder() {
    }

    MenuFolder(MenuLayout layout, MenuFolder parent, String name, String color) {
        this.layout = layout;
        this.parent = parent;
        this.name = name;
        this.color = ColorCodes.normalize(color);
    }

    public MenuLayout getLayout() {
        return layout;
    }

    public MenuFolder getParent() {
        return parent;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = ColorCodes.normalize(color);
    }
}
