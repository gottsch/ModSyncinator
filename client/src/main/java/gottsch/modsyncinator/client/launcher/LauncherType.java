package gottsch.modsyncinator.client.launcher;

/**
 * The launchers we can install packs to.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public enum LauncherType {
    CURSEFORGE("CurseForge"),
    PRISM("Prism Launcher");

    private final String label;

    LauncherType(String label) {
        this.label = label;
    }

    /** Name to show the player. */
    public String label() {
        return label;
    }
}
