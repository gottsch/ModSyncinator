package gottsch.modsyncinator.client.launcher;

import java.nio.file.Path;

/**
 * An instance in some launcher that was made from a pack.
 *
 * @param name what the instance's folder is called
 * @param address where the pack's manifest is
 *
 * @author Mark Gottschling on 12/19/2026
 */
public record PackInstance(LauncherType launcher, String name, Path gameDir, String packId,
                           String address) {}
