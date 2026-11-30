package ch.bonflow.masterdata;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One occupied place of a folder: either an article or a subfolder. */
@Entity
@Table(name = "menu_slot")
public class MenuSlot extends AbstractEntity {

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "folder_id", nullable = false)
    private MenuFolder folder;

    @Column(nullable = false)
    private int position;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "article_id")
    private Article article;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "child_folder_id")
    private MenuFolder childFolder;

    protected MenuSlot() {
    }

    MenuSlot(MenuFolder folder, int position, Article article, MenuFolder childFolder) {
        this.folder = folder;
        this.position = position;
        this.article = article;
        this.childFolder = childFolder;
    }

    public MenuFolder getFolder() {
        return folder;
    }

    void setFolder(MenuFolder folder) {
        this.folder = folder;
    }

    public int getPosition() {
        return position;
    }

    void setPosition(int position) {
        this.position = position;
    }

    public Article getArticle() {
        return article;
    }

    public MenuFolder getChildFolder() {
        return childFolder;
    }
}
