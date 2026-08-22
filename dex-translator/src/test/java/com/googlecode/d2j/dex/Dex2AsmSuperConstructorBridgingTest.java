package com.googlecode.d2j.dex;

import com.googlecode.d2j.node.DexFileNode;
import com.googlecode.d2j.smali.Smali;
import com.googlecode.dex2jar.test.TestUtils;
import com.googlecode.dex2jar.tools.Constants;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Dalvik allows {@code invoke-special} on a constructor of any class in the hierarchy, not only the direct
 * superclass. The JVM does not, so an intermediate class must be given a synthesized bridging constructor.
 * This locks the behavior added for that case across
 * {@link com.googlecode.dex2jar.ir.ts.ConstructorGenerator}, {@link com.googlecode.dex2jar.ir.ts.NewTransformer}
 * and {@link Dex2Asm#insertConstructors}.
 */
public class Dex2AsmSuperConstructorBridgingTest {

    // LSub; directly invokes LBaseBase;-><init>(I)V in its constructor, skipping its direct
    // superclass LBase;, which itself declares no constructor accepting an int.
    private static final String SKIP_LEVEL_SMALI =
            ".class LBaseBase;\n"
                    + ".super Ljava/lang/Object;\n"
                    + ".method public constructor <init>(I)V\n"
                    + "    .registers 2\n"
                    + "    invoke-direct {v0}, Ljava/lang/Object;-><init>()V\n"
                    + "    return-void\n"
                    + ".end method\n"
                    + ".class LBase;\n"
                    + ".super LBaseBase;\n"
                    + ".class LSub;\n"
                    + ".super LBase;\n"
                    + ".method public constructor <init>(I)V\n"
                    + "    .registers 2\n"
                    + "    invoke-direct {v0, v1}, LBaseBase;-><init>(I)V\n"
                    + "    return-void\n"
                    + ".end method\n";

    private static Map<String, byte[]> convert(String smali) {
        DexFileNode dfn = new DexFileNode();
        Smali.smaliFile("test", smali, dfn);

        Map<String, byte[]> classes = new HashMap<>();
        ClassVisitorFactory cvf = classInternalName -> {
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            return new ClassVisitor(Constants.ASM_VERSION, cw) {
                @Override
                public void visitEnd() {
                    super.visitEnd();
                    classes.put(classInternalName, cw.toByteArray());
                }
            };
        };

        new Dex2Asm().convertDex(dfn, cvf);
        return classes;
    }

    private static ClassNode readClass(byte[] data) {
        ClassNode cn = new ClassNode();
        new ClassReader(data).accept(cn, 0);
        return cn;
    }

    private static MethodNode findInit(ClassNode cn, String desc) {
        return cn.methods.stream()
                .filter(m -> "<init>".equals(m.name) && desc.equals(m.desc))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no <init>" + desc + " on " + cn.name));
    }

    private static MethodInsnNode firstSuperCall(MethodNode mn) {
        for (AbstractInsnNode insn : mn.instructions) {
            if (insn instanceof MethodInsnNode && "<init>".equals(((MethodInsnNode) insn).name)) {
                return (MethodInsnNode) insn;
            }
        }
        throw new AssertionError("no <init> call found in " + mn.name);
    }

    @Test
    public void generatesBridgingConstructorOnIntermediateClass() {
        Map<String, byte[]> classes = convert(SKIP_LEVEL_SMALI);
        assertEquals(3, classes.size());

        // Base did not declare a constructor accepting an int in the source, it must be synthesized.
        ClassNode base = readClass(classes.get("Base"));
        MethodNode baseCtor = findInit(base, "(I)V");
        MethodInsnNode baseSuperCall = firstSuperCall(baseCtor);
        assertEquals("BaseBase", baseSuperCall.owner, "the synthesized Base(I) must call BaseBase(I)");
        assertEquals("(I)V", baseSuperCall.desc);
    }

    @Test
    public void rewritesSkipLevelSuperCallToDirectSuperclass() {
        Map<String, byte[]> classes = convert(SKIP_LEVEL_SMALI);

        // Sub originally called BaseBase's constructor directly; that is not legal bytecode on the
        // JVM, so it must be rewritten to call the (possibly synthesized) constructor on Base instead.
        ClassNode sub = readClass(classes.get("Sub"));
        MethodNode subCtor = findInit(sub, "(I)V");
        MethodInsnNode subSuperCall = firstSuperCall(subCtor);
        assertEquals("Base", subSuperCall.owner, "Sub(I) must invoke its direct superclass Base(I)");
        assertEquals("(I)V", subSuperCall.desc);
    }

    @Test
    public void producesVerifiableBytecodeForAllClasses() throws Exception {
        for (byte[] data : convert(SKIP_LEVEL_SMALI).values()) {
            TestUtils.verify(new ClassReader(data));
        }
    }

    @Test
    public void noBridgingRequiredWhenNoSkipLevelCallsExist() {
        String smali = ".class LA;\n"
                + ".super Ljava/lang/Object;\n"
                + ".method public constructor <init>()V\n"
                + "    .registers 1\n"
                + "    invoke-direct {v0}, Ljava/lang/Object;-><init>()V\n"
                + "    return-void\n"
                + ".end method\n"
                + ".class LB;\n"
                + ".super LA;\n"
                + ".method public constructor <init>()V\n"
                + "    .registers 1\n"
                + "    invoke-direct {v0}, LA;-><init>()V\n"
                + "    return-void\n"
                + ".end method\n";

        Map<String, byte[]> classes = convert(smali);
        assertEquals(2, classes.size());

        ClassNode b = readClass(classes.get("B"));
        assertEquals(1, b.methods.stream().filter(m -> "<init>".equals(m.name)).count(),
                "no synthesized constructor should be added when every call already targets the direct superclass");
        MethodInsnNode bSuperCall = firstSuperCall(findInit(b, "()V"));
        assertEquals("A", bSuperCall.owner);
    }

    @Test
    public void throwsWhenAncestorClassIsMissingFromTheDexFile() {
        // LSub; extends LMid; (present), which extends the unresolvable LBase; (not part of this
        // dex file). Bridging LMid;'s constructor up to LBaseBase; requires walking through LBase;,
        // which cannot be resolved.
        String smali = ".class LMid;\n"
                + ".super LBase;\n"
                + ".class LSub;\n"
                + ".super LMid;\n"
                + ".method public constructor <init>(I)V\n"
                + "    .registers 2\n"
                + "    invoke-direct {v0, v1}, LBaseBase;-><init>(I)V\n"
                + "    return-void\n"
                + ".end method\n";

        RuntimeException ex = assertThrows(RuntimeException.class, () -> convert(smali));
        assertTrue(ex.getMessage().contains("No class found for constructor"), ex.getMessage());
    }

}
