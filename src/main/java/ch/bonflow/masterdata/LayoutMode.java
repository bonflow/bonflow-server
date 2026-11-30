package ch.bonflow.masterdata;

/** How the app arranges the articles of a device type. */
public enum LayoutMode {
    /** The standard menu: all articles by category, alphabetically. */
    ALPHABETICAL("Alphabetisch (Standard)"),
    /** Folders and slots as arranged in the admin. */
    CUSTOM("Frei angeordnet");

    private final String label;

    LayoutMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
