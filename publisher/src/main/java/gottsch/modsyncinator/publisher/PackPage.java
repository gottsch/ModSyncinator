package gottsch.modsyncinator.publisher;

import gottsch.modsyncinator.core.manifest.PackManifest;
import gottsch.modsyncinator.core.manifest.PackManifest.ArtworkImage;
import gottsch.modsyncinator.core.manifest.PackManifest.PackFile;
import gottsch.modsyncinator.core.manifest.PackManifest.Server;
import gottsch.modsyncinator.core.manifest.PackManifest.Side;
import gottsch.modsyncinator.core.manifest.PackManifest.Source;
import gottsch.modsyncinator.core.manifest.PackManifest.SourceType;
import gottsch.modsyncinator.core.net.PackLink;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The web page players open from the server's invite: what the pack is, and a button that
 * opens it in ModSyncinator. It is one file with nothing loaded from elsewhere, written
 * beside the manifest, and it works out the manifest's address from its own.
 *
 * @author Mark Gottschling on 12/20/2026
 */
public final class PackPage {
    /** Marks a page the publisher wrote, so it never replaces one the owner made. */
    static final String GENERATOR = "<meta name=\"generator\" content=\"ModSyncinator\">";
    /**
     * Where players get ModSyncinator, unless pack.json names another place: the latest
     * release's installer itself, which every release carries under this one name.
     */
    static final String DEFAULT_DOWNLOAD =
            "https://github.com/gottsch/ModSyncinator/releases/latest/download/ModSyncinator-Setup.exe";

    private PackPage() {}

    /** True if this page was written by the publisher, so it may be replaced. */
    static boolean isOurs(String html) {
        return html.contains(GENERATOR);
    }

    /**
     * @param manifestFile the manifest's file name, as published beside the page
     * @param download where players get ModSyncinator, or null for the usual place
     */
    static String render(PackManifest pack, String manifestFile, String download) {
        String getApp = download == null || download.isBlank() ? DEFAULT_DOWNLOAD : download;
        if (!isWebAddress(getApp)) {
            throw new IllegalArgumentException("The download address has to start with https://");
        }
        List<PackFile> mods = pack.files().stream()
                .filter(f -> f.side() != Side.SERVER && f.path().startsWith("mods/"))
                .sorted(Comparator.comparing(f -> displayName(f).toLowerCase(Locale.ROOT)))
                .toList();
        String name = escape(pack.name());
        StringBuilder html = new StringBuilder(16_384);
        html.append("""
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                """);
        html.append(GENERATOR).append('\n');
        html.append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; "
                + "img-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; "
                + "connect-src 'none'; base-uri 'none'; form-action 'none'\">\n");
        html.append("<meta name=\"referrer\" content=\"no-referrer\">\n");
        html.append("<title>").append(name).append("</title>\n");
        ArtworkImage icon = pack.artwork() == null ? null : pack.artwork().icon();
        if (icon != null) {
            html.append("<link rel=\"icon\" href=\"").append(escape(icon.file())).append("\">\n");
        }
        html.append("<style>\n").append(STYLE).append("</style>\n</head>\n<body>\n<main>\n");

        // Banner with the pack's name across its lower left, like the app's pack page.
        ArtworkImage banner = pack.artwork() == null ? null : pack.artwork().banner();
        html.append("<header class=\"banner\">");
        html.append(banner == null ? landscape(pack.id()) : "<img class=\"art\" alt=\"\" src=\""
                + escape(banner.file()) + "\">");
        html.append("<div class=\"heading\">");
        if (icon != null) {
            html.append("<img class=\"icon\" alt=\"\" src=\"").append(escape(icon.file()))
                    .append("\">");
        } else {
            html.append("<div class=\"icon letter\" aria-hidden=\"true\">")
                    .append(escape(firstLetter(pack.name()))).append("</div>");
        }
        html.append("<div><h1>").append(name).append("</h1><p class=\"versions\">Version ")
                .append(escape(pack.version())).append(" &middot; Minecraft ")
                .append(escape(pack.minecraft())).append(" &middot; ")
                .append(escape(loaderName(pack.loader().type()))).append(' ')
                .append(escape(pack.loader().version())).append("</p></div></div></header>\n");

        html.append("<section class=\"card\">\n<h2>Join in three steps</h2>\n<ol class=\"steps\">\n");
        html.append("<li><div><strong>Get ModSyncinator.</strong> It installs this pack into "
                + "CurseForge or Prism Launcher and keeps it up to date.</div>"
                + "<a class=\"button secondary\" href=\"").append(escape(getApp))
                .append("\" rel=\"noopener\">Download ModSyncinator</a></li>\n");
        html.append("<li><div><strong>Open the pack.</strong> ModSyncinator shows what it "
                + "is and asks before it installs anything.</div>"
                + "<a class=\"button primary\" id=\"open\" href=\"#\">Open in ModSyncinator</a>"
                + "</li>\n");
        html.append("<li><div><strong>Play.</strong> The server is added to your multiplayer "
                + "list.</div></li>\n</ol>\n");
        html.append("<p class=\"muted\">Nothing happened? Copy the pack link and paste it into "
                + "ModSyncinator's <em>Add a pack</em> page.</p>\n");
        html.append("<div class=\"copy\"><code id=\"link\">")
                .append(escape(manifestFile)).append("</code>"
                + "<button class=\"button secondary\" type=\"button\" data-copy=\"link\">"
                + "Copy pack link</button></div>\n</section>\n");

        List<Server> servers = pack.servers() == null ? List.of() : pack.servers();
        if (!servers.isEmpty()) {
            html.append("<section class=\"card\">\n<h2>").append(servers.size() == 1
                    ? "Server" : "Servers").append("</h2>\n");
            int i = 0;
            for (Server server : servers) {
                String id = "server" + i++;
                html.append("<div class=\"copy\"><div><div>").append(escape(server.name()))
                        .append("</div><code id=\"").append(id).append("\">")
                        .append(escape(server.address())).append("</code></div>"
                        + "<button class=\"button secondary\" type=\"button\" data-copy=\"")
                        .append(id).append("\">Copy address</button></div>\n");
            }
            html.append("</section>\n");
        }

        html.append("<section class=\"card\">\n<details>\n<summary><h2>")
                .append(mods.size()).append(mods.size() == 1 ? " mod" : " mods")
                .append("</h2><span class=\"muted\">Show the list</span></summary>\n<ul class=\"mods\">\n");
        for (PackFile mod : mods) {
            String page = pageOf(mod);
            html.append("<li>");
            if (page != null) {
                html.append("<a href=\"").append(escape(page)).append("\" rel=\"noopener\">")
                        .append(escape(displayName(mod))).append("</a>");
            } else {
                html.append(escape(displayName(mod)));
            }
            if (mod.side() == Side.CLIENT) {
                html.append(" <span class=\"tag\">players only</span>");
            }
            if (!mod.isRequired()) {
                html.append(" <span class=\"tag\">optional</span>");
            }
            html.append("</li>\n");
        }
        html.append("</ul>\n</details>\n</section>\n");

        html.append("<footer class=\"muted\">Mods are programs. Only install packs from people "
                + "you trust. Made with ModSyncinator.</footer>\n</main>\n");
        html.append("<script>\n").append(script(manifestFile)).append("</script>\n");
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    /** The mod's web page for players: its CurseForge file page or its Modrinth project. */
    private static String pageOf(PackFile mod) {
        for (Source source : mod.sources()) {
            if (source.type() == SourceType.CURSEFORGE && isWebAddress(source.page())) {
                return source.page();
            }
        }
        for (Source source : mod.sources()) {
            if (source.type() == SourceType.MODRINTH && source.projectId() != null
                    && source.projectId().matches("[A-Za-z0-9]{1,64}")) {
                return "https://modrinth.com/mod/" + source.projectId();
            }
        }
        return null;
    }

    private static String displayName(PackFile file) {
        if (file.name() != null && !file.name().isBlank()) {
            return file.name();
        }
        return file.path().substring(file.path().lastIndexOf('/') + 1);
    }

    static String loaderName(String type) {
        return switch (type == null ? "" : type.toLowerCase(Locale.ROOT)) {
            case "forge" -> "Forge";
            case "neoforge" -> "NeoForge";
            case "fabric" -> "Fabric";
            default -> type;
        };
    }

    private static String firstLetter(String name) {
        return name == null || name.isBlank() ? "?"
                : name.trim().substring(0, name.trim().offsetByCodePoints(0, 1))
                .toUpperCase(Locale.ROOT);
    }

    private static boolean isWebAddress(String address) {
        if (address == null) {
            return false;
        }
        try {
            URI uri = new URI(address);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** Safe in element text and in quoted attributes. */
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /** A JavaScript string literal that is also safe inside a script element. */
    private static String jsString(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c < 0x20 || c == '<' || c == '>' || c == '&' || c > 0x7e) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private static String script(String manifestFile) {
        return "const manifest = new URL(" + jsString(manifestFile) + ", location.href).href;\n"
                + "const scheme = " + jsString(PackLink.SCHEME) + ";\n"
                + """
                document.getElementById("link").textContent = manifest;
                if (location.protocol === "https:") {
                  document.getElementById("open").href =
                      scheme + "://add?pack=" + encodeURIComponent(manifest);
                } else {
                  const open = document.getElementById("open");
                  open.removeAttribute("href");
                  open.classList.add("disabled");
                  open.title = "Works once this page is published on an https address";
                }
                for (const button of document.querySelectorAll("[data-copy]")) {
                  button.addEventListener("click", async () => {
                    const text = document.getElementById(button.dataset.copy).textContent;
                    const label = button.textContent;
                    try {
                      await navigator.clipboard.writeText(text);
                      button.textContent = "Copied";
                    } catch (e) {
                      button.textContent = "Select it and copy";
                    }
                    setTimeout(() => { button.textContent = label; }, 1800);
                  });
                }
                """;
    }

    /**
     * A blocky landscape for a pack without a banner of its own. The colors, sizes and random
     * numbers are those of the app's Banner, so a pack has the same hills in both; change them
     * together. The sun is drawn apart so a narrow page trims the hills and not the sun.
     */
    private static String landscape(String packId) {
        int seed = packId.hashCode();
        return "<svg class=\"art\" viewBox=\"0 0 640 170\" preserveAspectRatio=\"xMinYMax slice\" "
                + "shape-rendering=\"crispEdges\" aria-hidden=\"true\">"
                + "<path d=\"" + hills(new Random(seed), 4, 8) + "\" fill=\"#0f6e56\"/>"
                + "<path d=\"" + hills(new Random(seed + 1L), 2, 5) + "\" fill=\"#04342c\"/></svg>"
                + "<svg class=\"art\" viewBox=\"0 0 640 170\" preserveAspectRatio=\"xMaxYMin slice\" "
                + "shape-rendering=\"crispEdges\" aria-hidden=\"true\">"
                + "<rect x=\"500\" y=\"28\" width=\"36\" height=\"36\" fill=\"#fac775\"/></svg>";
    }

    private static String hills(Random random, int lowest, int highest) {
        int block = 12;
        StringBuilder path = new StringBuilder("M0 170");
        int height = (lowest + highest) / 2;
        int x = 0;
        while (x < 640) {
            int columns = 2 + random.nextInt(4);
            height = Math.clamp(height + random.nextInt(5) - 2, lowest, highest);
            x += columns * block;
            path.append('V').append(170 - height * block).append('H').append(x);
        }
        return path.append("V170Z").toString();
    }

    private static final String STYLE = """
            :root { color-scheme: dark; }
            * { box-sizing: border-box; }
            body { margin: 0; background: #14171c; color: #eceff3;
              font: 15px/1.5 "Segoe UI", "SF Pro Text", "Noto Sans", system-ui, sans-serif; }
            main { max-width: 860px; margin: 0 auto; padding: 24px 16px 40px; }
            .banner { position: relative; height: 220px; border-radius: 12px; overflow: hidden;
              background: #085041; }
            .banner .art { position: absolute; inset: 0; width: 100%; height: 100%;
              object-fit: cover; }
            .banner::after { content: ""; position: absolute; inset: 0;
              background: linear-gradient(transparent 30%, rgba(0,0,0,.75)); }
            .heading { position: absolute; left: 24px; right: 24px; bottom: 18px; z-index: 1;
              display: flex; gap: 16px; align-items: center; }
            .icon { width: 72px; height: 72px; border-radius: 14px; flex: none;
              object-fit: cover; }
            .letter { display: grid; place-items: center; background: #5dcaa5; color: #04342c;
              font-size: 34px; font-weight: 700; }
            h1 { margin: 0; font-size: 30px; line-height: 1.15; color: #fff; }
            .versions { margin: 4px 0 0; color: #d5efe6; }
            .card { background: #1c2027; border-radius: 10px; padding: 20px 22px;
              margin-top: 16px; }
            h2 { margin: 0 0 12px; font-size: 17px; }
            .steps { list-style: none; counter-reset: step; margin: 0; padding: 0; }
            .steps li { counter-increment: step; display: flex; gap: 14px; align-items: center;
              padding: 12px 0; border-top: 1px solid #2b313a; }
            .steps li:first-child { border-top: 0; }
            .steps li::before { content: counter(step); flex: none; width: 30px; height: 30px;
              border-radius: 50%; display: grid; place-items: center; background: #2a303a;
              font-weight: 700; }
            .steps li > div { flex: 1; }
            .button { display: inline-flex; align-items: center; justify-content: center;
              border: 0; border-radius: 8px; padding: 0 16px; min-height: 38px; font: inherit;
              text-decoration: none; cursor: pointer; white-space: nowrap; }
            .primary { background: #5dcaa5; color: #04342c; font-weight: 700;
              min-height: 44px; padding: 0 22px; }
            .primary:hover { background: #9fe1cb; }
            .secondary { background: #2a303a; color: #eceff3; }
            .secondary:hover { background: #353d49; }
            .disabled { background: #2a303a; color: #9aa4b1; cursor: default; }
            .button:focus-visible, summary:focus-visible, a:focus-visible {
              outline: 2px solid #eceff3; outline-offset: 2px; }
            .copy { display: flex; gap: 12px; align-items: center; justify-content: space-between;
              background: #14171c; border-radius: 8px; padding: 10px 12px; margin-top: 10px; }
            .copy > div, .copy code { min-width: 0; }
            code { font: 14px/1.4 Consolas, "SF Mono", monospace; color: #c3cad4;
              overflow-wrap: anywhere; }
            .muted { color: #9aa4b1; }
            .card .muted { margin: 14px 0 0; }
            summary { display: flex; align-items: baseline; gap: 12px; cursor: pointer;
              list-style: none; }
            summary::-webkit-details-marker { display: none; }
            summary h2 { margin: 0; }
            details[open] summary .muted { visibility: hidden; }
            .mods { columns: 2 260px; margin: 14px 0 0; padding: 0; list-style: none; }
            .mods li { break-inside: avoid; padding: 3px 0; }
            a { color: #9fe1cb; }
            .tag { font-size: 12px; color: #9aa4b1; border: 1px solid #2b313a;
              border-radius: 6px; padding: 0 6px; margin-left: 4px; }
            footer { margin-top: 20px; font-size: 13px; text-align: center; }
            @media (max-width: 560px) {
              .steps li, .copy { flex-wrap: wrap; }
              .banner { height: 180px; }
              h1 { font-size: 24px; }
            }
            """;
}
