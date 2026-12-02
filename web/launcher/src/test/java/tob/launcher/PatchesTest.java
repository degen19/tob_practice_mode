package tob.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

class PatchesTest {
    private static final String JAGEX_MODULUS = "876c" + "ab".repeat(126);
    private static final String OUR_MODULUS = "d2a7" + "01".repeat(126);
    private static final String HOST = "tob.example.com";

    private final Patches patches = new Patches(HOST, OUR_MODULUS);

    @Test
    void savedJagexLoginsReadAsEmptyAndAreNeverWritten() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, Patches.SESSION_STORE, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor load = cw.visitMethod(Opcodes.ACC_PUBLIC, "load", "()Ljava/util/List;", null, new String[] {"java/io/IOException"});
        load.visitCode();
        load.visitTypeInsn(Opcodes.NEW, "java/io/IOException");
        load.visitInsn(Opcodes.DUP);
        load.visitLdcInsn("saved Jagex session read");
        load.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/IOException", "<init>", "(Ljava/lang/String;)V", false);
        load.visitInsn(Opcodes.ATHROW);
        load.visitMaxs(0, 0);
        load.visitEnd();
        MethodVisitor save = cw.visitMethod(Opcodes.ACC_PUBLIC, "save", "(Ljava/util/List;)V", null, new String[] {"java/io/IOException"});
        save.visitCode();
        save.visitTypeInsn(Opcodes.NEW, "java/io/IOException");
        save.visitInsn(Opcodes.DUP);
        save.visitLdcInsn("saved Jagex session written");
        save.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/IOException", "<init>", "(Ljava/lang/String;)V", false);
        save.visitInsn(Opcodes.ATHROW);
        save.visitMaxs(0, 0);
        save.visitEnd();
        cw.visitEnd();

        List<Patches.Hit> hits = new ArrayList<>();
        byte[] patched = patches.transform(cw.toByteArray(), hits);
        assertEquals(2, hits.size());
        Class<?> type = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define() {
                return defineClass(Patches.SESSION_STORE.replace('/', '.'), patched, 0, patched.length);
            }
        }.define();
        Object store = type.getConstructor().newInstance();
        assertEquals(List.of(), type.getMethod("load").invoke(store));
        type.getMethod("save", List.class).invoke(store, List.of("session"));
        assertNull(Patches.check(List.of(
            new Patches.Hit(Patches.Kind.JAV_CONFIG_HOST, "a", "b"),
            new Patches.Hit(Patches.Kind.GAME_HOST, "a", "b"),
            new Patches.Hit(Patches.Kind.RSA_MODULUS, "a", "b"))));
    }

    @Test
    void javConfigCheckAcceptsLoopbackOnlyInClientLoader() {
        byte[] loader = classWith(Patches.CLIENT_LOADER, "downloadConfig", m -> ldc(m, ".jagex.com"));
        byte[] other = classWith("aa", "x", m -> ldc(m, ".jagex.com"));
        List<Patches.Hit> hits = new ArrayList<>();
        assertEquals(List.of("127.0.0.1"), strings(patches.transform(loader, hits), "downloadConfig"));
        assertNull(patches.transform(other, hits));
        assertEquals(1, hits.size());
    }

    @Test
    void hostCheckOnlyInMethodsThatFailWithInvalidHost() {
        byte[] bytes = classWith("ud", "ahv", m -> {
            ldc(m, "jagex.com");
            ldc(m, "invalidhost");
            ldc(m, "127.0.0.1");
            ldc(m, "192.168.1.");
        });
        bytes = addMethod(bytes, "other", m -> ldc(m, "127.0.0.1"));
        List<Patches.Hit> hits = new ArrayList<>();
        byte[] patched = patches.transform(bytes, hits);
        assertEquals(List.of("jagex.com", "invalidhost", HOST, "192.168.1."), strings(patched, "ahv"));
        assertEquals(List.of("127.0.0.1"), strings(patched, "other"));
        assertEquals(1, hits.size());
    }

    @Test
    void modulusOnlyWhenParsedInBase16() {
        byte[] bytes = classWith("ar", "<clinit>", m -> {
            m.visitLdcInsn(JAGEX_MODULUS);
            m.visitIntInsn(Opcodes.BIPUSH, 16);
            m.visitInsn(Opcodes.POP2);
            m.visitLdcInsn(JAGEX_MODULUS);
            m.visitIntInsn(Opcodes.BIPUSH, 10);
            m.visitInsn(Opcodes.POP2);
        });
        List<Patches.Hit> hits = new ArrayList<>();
        assertEquals(List.of(OUR_MODULUS, JAGEX_MODULUS), strings(patches.transform(bytes, hits), "<clinit>"));
        assertEquals(1, hits.size());
    }

    @Test
    void checkWantsEachPatchPoint() {
        List<Patches.Hit> hits = new ArrayList<>(List.of(
            new Patches.Hit(Patches.Kind.JAV_CONFIG_HOST, "a", "m"),
            new Patches.Hit(Patches.Kind.GAME_HOST, "b", "m"),
            new Patches.Hit(Patches.Kind.GAME_HOST, "b", "n")));
        assertNotNull(Patches.check(hits));
        hits.add(new Patches.Hit(Patches.Kind.RSA_MODULUS, "c", "m"));
        assertNull(Patches.check(hits));
        hits.add(new Patches.Hit(Patches.Kind.RSA_MODULUS, "d", "m"));
        assertNotNull(Patches.check(hits));
    }

    @Test
    void scriptOverlaysAreAppliedWhateverTheCacheHash() throws Exception {
        byte[] bytes = classWith("vs", "bc", m -> {
            m.visitLdcInsn("expected");
            m.visitLdcInsn("actual");
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
            m.visitInsn(Opcodes.POP);
            ldc(m, "Mismatch in overlaid cache archive hash for {}/{}: {} != {}");
        });
        List<Patches.Hit> hits = new ArrayList<>();
        byte[] patched = patches.transform(bytes, hits);
        assertEquals(List.of(new Patches.Hit(Patches.Kind.SCRIPT_OVERLAYS, "vs", "bc")), hits);
        ClassNode node = new ClassNode();
        new ClassReader(patched).accept(node, 0);
        MethodNode method = node.methods.stream().filter(m -> m.name.equals("bc")).findFirst().orElseThrow();
        List<Integer> ops = new ArrayList<>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn.getOpcode() >= 0) ops.add(insn.getOpcode());
        }
        assertEquals(List.of(Opcodes.LDC, Opcodes.LDC, Opcodes.POP2, Opcodes.ICONST_1, Opcodes.POP), ops.subList(0, 5));
        assertNull(patches.transform(classWith("aa", "x", m -> ldc(m, "Replacing archive {}/{}")), new ArrayList<>()));
    }

    @Test
    void rejectsANonHexModulus() {
        assertThrows(IllegalArgumentException.class, () -> new Patches(HOST, "not a modulus"));
    }

    private static void ldc(MethodVisitor m, String value) {
        m.visitLdcInsn(value);
        m.visitInsn(Opcodes.POP);
    }

    @Test
    void defaultWorldNeverChangesOrSavesTheWorld() {
        byte[] bytes = classWith(Patches.DEFAULT_WORLD, "applyWorld", m -> ldc(m, "changeWorld"));
        bytes = addMethod(bytes, "onWorldChanged", m -> ldc(m, "lastWorld"));
        bytes = addMethod(bytes, "startUp", m -> ldc(m, "keep"));
        List<Patches.Hit> hits = new ArrayList<>();
        byte[] patched = patches.transform(bytes, hits);
        assertEquals(List.of(), strings(patched, "applyWorld"));
        assertEquals(List.of(), strings(patched, "onWorldChanged"));
        assertEquals(List.of("keep"), strings(patched, "startUp"));
        assertEquals(2, hits.stream().filter(h -> h.kind() == Patches.Kind.DEFAULT_WORLD).count());
        assertTrue(Agent.isCandidate(Patches.DEFAULT_WORLD, bytes));
    }

    private static byte[] classWith(String name, String method, Consumer<MethodVisitor> body) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        writer.visitEnd();
        return addMethod(writer.toByteArray(), method, body);
    }

    private static byte[] addMethod(byte[] bytes, String name, Consumer<MethodVisitor> body) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(writer, 0);
        int access = Opcodes.ACC_STATIC | (name.equals("<clinit>") ? 0 : Opcodes.ACC_PUBLIC);
        MethodVisitor m = writer.visitMethod(access, name, "()V", null, null);
        m.visitCode();
        body.accept(m);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        return writer.toByteArray();
    }

    private static List<String> strings(byte[] bytes, String method) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<String> found = new ArrayList<>();
        for (MethodNode m : node.methods) {
            if (!m.name.equals(method)) {
                continue;
            }
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String s) {
                    found.add(s);
                }
            }
        }
        return found;
    }
}
