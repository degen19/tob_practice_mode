package tob.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import org.junit.jupiter.api.Test;

class NetworkShieldTest {
    @Test
    void blocksRuneLiteAndCrowdsourcing() {
        assertTrue(NetworkShield.blocked("api.runelite.net"));
        assertTrue(NetworkShield.blocked("CROWDSOURCE.runescape.wiki"));
        assertFalse(NetworkShield.blocked("static.runelite.net"));
        assertFalse(NetworkShield.blocked("repo.runelite.net"));
        assertFalse(NetworkShield.blocked("prices.runescape.wiki"));
        assertFalse(NetworkShield.blocked("play-uk.osrstob.com"));
    }

    @Test
    void selectorSendsBlockedHostsNowhere() {
        ProxySelector before = ProxySelector.getDefault();
        try {
            NetworkShield.install();
            Proxy p = ProxySelector.getDefault().select(URI.create("https://crowdsource.runescape.wiki/runelite")).get(0);
            assertEquals("/127.0.0.1:9", p.address().toString());
            Proxy open = ProxySelector.getDefault().select(URI.create("https://static.runelite.net/x")).get(0);
            assertFalse(open.address() != null && open.address().toString().equals("/127.0.0.1:9"));
        } finally {
            ProxySelector.setDefault(before);
        }
    }

    @Test
    void wikiPricesBecomeRuneLitePrices() {
        String wiki = "{\"data\":{\"2\":{\"high\":200,\"highTime\":1,\"low\":100,\"lowTime\":1},"
            + "\"4151\":{\"high\":null,\"low\":1500000},\"9\":{\"high\":null,\"low\":null}}}";
        JsonArray out = JsonParser.parseString(NetworkShield.toRuneLite(wiki)).getAsJsonArray();
        assertEquals(2, out.size());
        for (var e : out) {
            var o = e.getAsJsonObject();
            long want = o.get("id").getAsInt() == 2 ? 150 : 1500000;
            assertEquals(want, o.get("price").getAsLong());
            assertEquals(want, o.get("wikiPrice").getAsLong());
        }
    }
}
