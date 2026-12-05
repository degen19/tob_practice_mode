package tob.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Properties;
import org.junit.jupiter.api.Test;

class RuneLiteServicesTest {
    private static Properties original() {
        Properties p = new Properties();
        p.setProperty("runelite.api.base", "https://api.runelite.net/runelite-1.13.9");
        p.setProperty("runelite.session", "https://api.runelite.net/session");
        p.setProperty("runelite.ws", "https://api.runelite.net/ws2");
        p.setProperty("runelite.pluginhub.url", "https://repo.runelite.net/plugins");
        p.setProperty("runelite.static.base", "https://static.runelite.net");
        return p;
    }

    @Test
    void nothingReportsToRuneLite() {
        Properties p = RuneLiteServices.override(original(), 5000, "https://play-uk.osrstob.com/ws2");
        assertEquals("https://play-uk.osrstob.com/ws2", p.getProperty("runelite.ws"));
        assertEquals("http://127.0.0.1:5000/runelite-stub/api", p.getProperty("runelite.api.base"));
        assertEquals("http://127.0.0.1:5000/runelite-stub/session", p.getProperty("runelite.session"));
        for (String key : new String[] {"runelite.ws", "runelite.api.base", "runelite.session"}) {
            assertFalse(p.getProperty(key).contains("runelite.net"), key);
        }
    }

    @Test
    void pluginHubStays() {
        Properties p = RuneLiteServices.override(original(), 5000, null);
        assertEquals("https://repo.runelite.net/plugins", p.getProperty("runelite.pluginhub.url"));
        assertEquals("https://static.runelite.net", p.getProperty("runelite.static.base"));
        assertEquals("http://127.0.0.1:5000/runelite-stub/ws2", p.getProperty("runelite.ws"));
    }
}
