package ch.bonflow.masterdata;

/** Kind of device the app runs on; each has its own menu layout. */
public enum DeviceType {
    PHONE("Smartphone"),
    TABLET("Tablet");

    private final String label;

    DeviceType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
