package tob.launcher;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class WorldsTest {
    private static ServerConfig.World world(int id, String host, String activity, int location) {
        ServerConfig.World w = new ServerConfig.World();
        w.id = id;
        w.host = host;
        w.activity = activity;
        w.location = location;
        return w;
    }

    private final ServerConfig.World uk = world(255, "uk.osrstob.com", "ToB Practice - UK", 1);
    private final ServerConfig.World us = world(256, "us.osrstob.com", "ToB Practice - US", 0);

    @Test
    void theClientsListHasEveryWorld() throws Exception {
        byte[] list = Worlds.clientList(List.of(uk, us));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(list));
        assertEquals(list.length - 4, in.readInt());
        assertEquals(2, in.readShort());
        for (ServerConfig.World w : List.of(uk, us)) {
            assertEquals(w.id, in.readShort());
            assertEquals(1, in.readInt());
            assertEquals(w.host, text(in));
            assertEquals(w.activity, text(in));
            assertEquals(w.location, in.readByte());
            assertEquals(0, in.readShort());
        }
        assertEquals(0, in.available());
    }

    private static String text(DataInputStream in) throws Exception {
        StringBuilder text = new StringBuilder();
        for (int c = in.read(); c != 0; c = in.read()) text.append((char) c);
        return text.toString();
    }

    @Test
    void theListSurvivesTheAgentsProperties() {
        List<ServerConfig.World> read = Worlds.read(Worlds.write(List.of(uk, us)));
        assertArrayEquals(Worlds.clientList(List.of(uk, us)), Worlds.clientList(read));
    }

    @Test
    void theQuickestWorldIsStartedOnAndTheFirstWhenNoneAnswers() {
        assertEquals(us, Worlds.nearest(List.of(uk, us), w -> w == us ? 20 : 90));
        assertEquals(uk, Worlds.nearest(List.of(uk, us), w -> Long.MAX_VALUE));
        assertEquals(uk, Worlds.nearest(List.of(uk), w -> { throw new AssertionError("one world needs no ping"); }));
    }

    @Test
    void theHostCheckTakesTheWorldsOwnDomainAndNoWider() {
        assertEquals(".osrstob.com", Worlds.sharedHostEnding(List.of(uk, us)));
        assertEquals("uk.osrstob.com", Worlds.sharedHostEnding(List.of(uk)));
        assertThrows(IllegalArgumentException.class, () -> Worlds.sharedHostEnding(List.of(uk, world(256, "us.example.com", "x", 0))));
    }

    @Test
    void aServerJsonWithoutWorldsStillHasItsOne() {
        ServerConfig config = ServerConfig.parse("{\"name\":\"ToB Practice\",\"revision\":242,\"game\":{\"host\":\"uk.osrstob.com\",\"port\":43594,\"modulus\":\"aa\"},"
            + "\"runelite\":{\"bootstrap\":\"b\",\"bootstrapSha256\":\"c\"}}");
        assertEquals(1, config.worlds().size());
        assertEquals(255, config.worlds().get(0).id);
        assertEquals("uk.osrstob.com", config.worlds().get(0).host);
    }

    @Test
    void runeLitesListIsItsApisJson() {
        assertEquals("{\"worlds\":[{\"id\":256,\"types\":[\"MEMBERS\"],\"address\":\"us.osrstob.com\",\"activity\":\"ToB Practice - US\",\"location\":0,\"players\":0}]}",
            Worlds.runeLiteList(List.of(us)));
    }
}
