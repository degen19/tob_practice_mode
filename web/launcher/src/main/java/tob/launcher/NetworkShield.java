package tob.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Keeps the client from sending anything to RuneLite or the wiki's crowdsourcing: connections to those hosts go to a
 * closed loopback port. RuneLiteServices already points RuneLite's own services at the stub; this catches the
 * hardcoded ones (crowdsourcing posts straight to the wiki) and anything that slips past.
 */
final class NetworkShield {
    static final Set<String> BLOCKED = Set.of(
        "api.runelite.net",
        "runelite.net",
        "crowdsource.runescape.wiki"
    );

    static final String PRICES_URL = "https://prices.runescape.wiki/api/v1/osrs/latest";
    private static final Duration PRICES_FRESH = Duration.ofMinutes(30);
    private static final Proxy DEAD_END = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 9));

    private static byte[] prices;
    private static long pricesAt;

    private NetworkShield() {}

    static boolean blocked(String host) {
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return BLOCKED.contains(h);
    }

    static void install() {
        ProxySelector.setDefault(new Selector(ProxySelector.getDefault()));
    }

    /** Item prices for RuneLite (its prices.js shape), from the wiki's real-time prices, cached for half an hour. */
    static synchronized byte[] prices() throws IOException {
        long now = System.currentTimeMillis();
        if (prices != null && now - pricesAt < PRICES_FRESH.toMillis()) {
            return prices;
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(PRICES_URL))
            .header("User-Agent", "ToB Practice launcher - item prices")
            .timeout(Duration.ofSeconds(15))
            .build();
        try {
            HttpResponse<String> response = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IOException("wiki prices answered " + response.statusCode());
            }
            prices = toRuneLite(response.body()).getBytes(StandardCharsets.UTF_8);
            pricesAt = now;
            return prices;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    static String toRuneLite(String wikiLatest) {
        JsonObject data = JsonParser.parseString(wikiLatest).getAsJsonObject().getAsJsonObject("data");
        JsonArray out = new JsonArray();
        for (Map.Entry<String, JsonElement> entry : data.entrySet()) {
            JsonObject p = entry.getValue().getAsJsonObject();
            long high = value(p, "high");
            long low = value(p, "low");
            long price = high > 0 && low > 0 ? (high + low) / 2 : Math.max(high, low);
            if (price <= 0) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", Integer.parseInt(entry.getKey()));
            item.addProperty("price", price);
            item.addProperty("wikiPrice", price);
            out.add(item);
        }
        return out.toString();
    }

    private static long value(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsLong();
    }

    private static final class Selector extends ProxySelector {
        private final ProxySelector fallback;

        Selector(ProxySelector fallback) {
            this.fallback = fallback;
        }

        @Override
        public List<Proxy> select(URI uri) {
            if (blocked(uri.getHost())) {
                return List.of(DEAD_END);
            }
            return fallback != null ? fallback.select(uri) : List.of(Proxy.NO_PROXY);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException e) {
            if (fallback != null && !blocked(uri.getHost())) {
                fallback.connectFailed(uri, address, e);
            }
        }
    }
}
