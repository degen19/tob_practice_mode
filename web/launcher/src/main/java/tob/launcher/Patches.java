package tob.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The three changes that point RuneLite at this server instead of Jagex's. Each is found by what
 * the code does, never by an obfuscated name, so a new RuneLite pin either still matches or fails
 * the verify pass before anyone launches it.
 *
 * <ul>
 *   <li>jav_config host: RuneLite only fetches a jav_config from *.jagex.com or *.runescape.com.
 *       The launcher serves one on 127.0.0.1, so ".jagex.com" becomes "127.0.0.1".
 *   <li>Game host: the client's own host check (the methods that fail with "invalidhost") lets
 *       127.0.0.1 through; that literal becomes this server's host.
 *   <li>Login key: the RSA modulus literal becomes this server's modulus.
 *   <li>Saved Jagex logins: RuneLite's own store of Jagex account sessions reads as empty and is never written, so
 *       the login screen asks for this server's username and password instead of offering the player's real
 *       account. The file itself is left alone for their normal RuneLite.
 *   <li>Default World: RuneLite's plugin switches the client to the player's saved default (or last) world on start,
 *       looked up in RuneLite's list of Jagex worlds, which sends the login to Jagex ("RuneScape has been updated").
 *       Its world change does nothing and it saves no world, so the client stays on this server's world.
 *   <li>Script overlays: RuneLite swaps its own versions of some game scripts (with the hooks plugins such as
 *       Spellbook reordering rely on) in only when the cache's copy hashes to the vanilla one. This server's cache
 *       build recompiles every script, so none match; the hash test always passes.
 * </ul>
 */
public final class Patches {
    public static final String CLIENT_LOADER = "net/runelite/client/rs/ClientLoader";
    public static final String SESSION_STORE = "net/runelite/client/rs/auth/SessionStore";
    public static final String DEFAULT_WORLD = "net/runelite/client/plugins/defaultworld/DefaultWorldPlugin";

    private static final String JAGEX_CONFIG_SUFFIX = ".jagex.com";
    private static final String LOOPBACK = "127.0.0.1";
    private static final String INVALID_HOST = "invalidhost";
    private static final String OVERLAY_MISMATCH = "Mismatch in overlaid cache archive hash";
    private static final Pattern MODULUS = Pattern.compile("[0-9a-f]{200,}");

    public enum Kind {
        JAV_CONFIG_HOST,
        GAME_HOST,
        RSA_MODULUS,
        SAVED_JAGEX_LOGINS,
        DEFAULT_WORLD,
        SCRIPT_OVERLAYS,
    }

    public record Hit(Kind kind, String owner, String method) {}

    private final String gameHost;
    private final String modulus;

    public Patches(String gameHost, String modulus) {
        this.gameHost = gameHost;
        this.modulus = modulus.toLowerCase();
        if (!MODULUS.matcher(this.modulus).matches()) {
            throw new IllegalArgumentException("modulus is not a hex RSA modulus");
        }
    }

    /** Returns the patched class, or null when the class needs no change. */
    public byte[] transform(byte[] classBytes, List<Hit> hits) {
        ClassReader reader = new ClassReader(classBytes);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        List<Hit> found = new ArrayList<>();
        if (node.name.equals(SESSION_STORE)) {
            for (MethodNode method : node.methods) {
                if (method.name.equals("load") && method.desc.equals("()Ljava/util/List;")) {
                    replaceBody(method, new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Collections", "emptyList", "()Ljava/util/List;", false), new InsnNode(Opcodes.ARETURN));
                    found.add(new Hit(Kind.SAVED_JAGEX_LOGINS, node.name, method.name));
                } else if (method.name.equals("save") && method.desc.equals("(Ljava/util/List;)V")) {
                    replaceBody(method, new InsnNode(Opcodes.RETURN));
                    found.add(new Hit(Kind.SAVED_JAGEX_LOGINS, node.name, method.name));
                }
            }
        }
        if (node.name.equals(DEFAULT_WORLD)) {
            for (MethodNode method : node.methods) {
                if (method.desc.endsWith(")V") && (method.name.equals("applyWorld") || method.name.equals("onWorldChanged"))) {
                    replaceBody(method, new InsnNode(Opcodes.RETURN));
                    found.add(new Hit(Kind.DEFAULT_WORLD, node.name, method.name));
                }
            }
        }
        for (MethodNode method : node.methods) {
            if (containsLdcStarting(method, OVERLAY_MISMATCH) && acceptAnyOverlayHash(method)) {
                found.add(new Hit(Kind.SCRIPT_OVERLAYS, node.name, method.name));
            }
        }
        for (MethodNode method : node.methods) {
            boolean hostCheck = containsLdc(method, INVALID_HOST);
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (!(insn instanceof LdcInsnNode ldc) || !(ldc.cst instanceof String value)) {
                    continue;
                }
                if (node.name.equals(CLIENT_LOADER) && value.equals(JAGEX_CONFIG_SUFFIX)) {
                    ldc.cst = LOOPBACK;
                    found.add(new Hit(Kind.JAV_CONFIG_HOST, node.name, method.name));
                } else if (hostCheck && value.equals(LOOPBACK)) {
                    ldc.cst = gameHost;
                    found.add(new Hit(Kind.GAME_HOST, node.name, method.name));
                } else if (MODULUS.matcher(value).matches() && isRadix16(ldc.getNext())) {
                    ldc.cst = modulus;
                    found.add(new Hit(Kind.RSA_MODULUS, node.name, method.name));
                }
            }
        }
        if (found.isEmpty()) {
            return null;
        }
        hits.addAll(found);
        ClassWriter writer = new ClassWriter(reader, 0);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** The overlay loader compares the expected hash with the cache's by String.equals: that answer becomes true. */
    private static boolean acceptAnyOverlayHash(MethodNode method) {
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals("java/lang/String") && call.name.equals("equals")
                && call.desc.equals("(Ljava/lang/Object;)Z")) {
                method.instructions.insert(call, new InsnNode(Opcodes.ICONST_1));
                method.instructions.set(call, new InsnNode(Opcodes.POP2));
                return true;
            }
        }
        return false;
    }

    private static boolean containsLdcStarting(MethodNode method, String prefix) {
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String value && value.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static void replaceBody(MethodNode method, AbstractInsnNode... insns) {
        method.instructions.clear();
        for (AbstractInsnNode insn : insns) method.instructions.add(insn);
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
        method.maxStack = 1;
    }

    private static boolean containsLdc(MethodNode method, String value) {
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LdcInsnNode ldc && value.equals(ldc.cst)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRadix16(AbstractInsnNode next) {
        while (next != null && next.getOpcode() == -1) {
            next = next.getNext();
        }
        return next instanceof IntInsnNode push && push.getOpcode() == Opcodes.BIPUSH && push.operand == 16;
    }

    /** What a correct pin must give: one config check, at least one host check, one key. */
    public static String check(List<Hit> hits) {
        long config = hits.stream().filter(h -> h.kind() == Kind.JAV_CONFIG_HOST).count();
        long host = hits.stream().filter(h -> h.kind() == Kind.GAME_HOST).count();
        long rsa = hits.stream().filter(h -> h.kind() == Kind.RSA_MODULUS).count();
        if (config == 1 && host >= 1 && rsa == 1) {
            return null;
        }
        return "patch points found: jav_config check " + config + " (want 1), host check " + host
            + " (want 1+), RSA modulus " + rsa + " (want 1)";
    }
}
