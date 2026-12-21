package gottsch.modsyncinator.core;

import gottsch.modsyncinator.core.net.PackLink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Mark Gottschling on 12/20/2026
 */
class PackLinkTest {
    private static final String ADDRESS = "https://example.github.io/pack/manifest.json?v=2&x=1";

    @Test
    void survivesARoundTrip() {
        String link = PackLink.of(ADDRESS);
        assertTrue(link.startsWith("modsyncinator://add?pack=https%3A%2F%2F"));
        assertTrue(PackLink.isPackLink(link));
        assertEquals(ADDRESS, PackLink.address(link));
    }

    @Test
    void acceptsWhatBrowsersPassOn() {
        assertEquals("https://a.example/m.json",
                PackLink.address("  MODSYNCINATOR://add/?pack=https%3A%2F%2Fa.example%2Fm.json "));
        assertEquals("https://a.example/m.json",
                PackLink.address("modsyncinator://add?from=page&pack=https://a.example/m.json"));
    }

    @Test
    void leavesOtherTextAlone() {
        assertFalse(PackLink.isPackLink(ADDRESS));
        assertEquals(ADDRESS, PackLink.address("  " + ADDRESS + "\n"));
        assertEquals("C:\\packs\\manifest.json", PackLink.address("C:\\packs\\manifest.json"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "modsyncinator://add?pack=http%3A%2F%2Fa.example%2Fm.json",
            "modsyncinator://add?pack=file%3A%2F%2F%2FC%3A%2Fm.json",
            "modsyncinator://add?pack=C%3A%5Cm.json",
            "modsyncinator://add?pack=https%3A%2F%2F",
            "modsyncinator://add",
            "modsyncinator://add?pack=",
            "modsyncinator://remove?pack=https%3A%2F%2Fa.example%2Fm.json",
            "modsyncinator://add/evil?pack=https%3A%2F%2Fa.example%2Fm.json",
            "modsyncinator://add?pack=https%3A%2F%2Fa.example%2Fa&pack=https%3A%2F%2Fb.example%2Fb",
            "modsyncinator:add pack",
            "modsyncinator://add?pack=https%3A%2F%2Fa.example%3A8443%2Fm.json",
            "modsyncinator://add?pack=https%3A%2F%2Fuser%40a.example%2Fm.json",
    })
    void refusesBadLinks(String link) {
        assertThrows(IllegalArgumentException.class, () -> PackLink.address(link));
    }

    @Test
    void refusesHugeLinks() {
        String link = PackLink.of("https://a.example/" + "a".repeat(3000));
        assertThrows(IllegalArgumentException.class, () -> PackLink.address(link));
    }

    @Test
    void onlyMakesLinksForHttps() {
        assertThrows(IllegalArgumentException.class, () -> PackLink.of("http://a.example/m.json"));
    }
}
