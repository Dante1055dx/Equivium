package io.github.dante1055dx.equivium.fixes.eventbus;

import io.github.dante1055dx.equivium.fixes.eventbus.DispatchPlan.Step;
import io.github.dante1055dx.equivium.fixes.eventbus.DispatchPlan.Kind;
import net.minecraftforge.eventbus.api.IEventExceptionHandler;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * Compiles a {@link DispatchPlan} into a hidden class ({@code defineHiddenClassWithClassData}): every listener, every ASMEventHandler handler and
 * every filter is {@code static final} (constants for the JIT), and every step is its own call. The steps go in chunks of
 * {@value #CHUNK_SIZE} (static methods) so that the JIT compiles each one and inlines what fits. Each chunk has its own try/catch: the
 * index of the listener that threw is kept in a local variable, as in vanilla's loop, and the exception handler receives bus, event, list and
 * index before rethrowing.
 */
final class DispatchCompiler implements Opcodes {
    static final int CHUNK_SIZE = 24;
    private static final String CLASS_NAME = "io/github/dante1055dx/equivium/fixes/eventbus/CompiledDispatch";
    private static final String EVENT = "net/minecraftforge/eventbus/api/Event";
    private static final String LISTENER = "net/minecraftforge/eventbus/api/IEventListener";
    private static final String GENERIC_EVENT = "net/minecraftforge/eventbus/api/IGenericEvent";
    private static final String EXCEPTION_HANDLER = "net/minecraftforge/eventbus/api/IEventExceptionHandler";
    private static final String D_LISTENER = "L" + LISTENER + ";", D_TYPE = "Ljava/lang/reflect/Type;", D_ERRORS = "L" + EXCEPTION_HANDLER + ";";
    private static final String D_CHUNK = "(L" + EVENT + ";Lnet/minecraftforge/eventbus/EventBus;[" + D_LISTENER + ")V";
    private static final String D_INVOKE = "(L" + EVENT + ";)V";

    private DispatchCompiler() {}

    /** A constant of the class: field name, descriptor and value (it goes in the class data, in the same order). */
    private record Constant(String field, String desc, Object value) {}

    static Dispatcher compile(List<Step> plan, IEventExceptionHandler errors) throws Throwable {
        List<Constant> constants = new ArrayList<>();
        constants.add(new Constant("errores", D_ERRORS, errors));
        List<List<Step>> chunks = new ArrayList<>();
        List<Step> current = new ArrayList<>();
        for (Step p : plan) {
            if (p.kind() == Kind.SKIP) continue;
            if (p.kind() == Kind.CALL) {
                constants.add(new Constant("o" + p.index(), D_LISTENER, p.listener()));
            } else {
                constants.add(new Constant("m" + p.index(), D_LISTENER, p.handler()));
                if (p.filter() != null) constants.add(new Constant("f" + p.index(), D_TYPE, p.filter()));
            }
            current.add(p);
            if (current.size() == CHUNK_SIZE) {
                chunks.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) chunks.add(current);

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            // Frames only merge equal types (locals do not change type); just in case, without loading classes.
            @Override
            protected String getCommonSuperClass(String a, String b) { return "java/lang/Object"; }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, CLASS_NAME, null, "java/lang/Object",
                new String[] {"io/github/dante1055dx/equivium/fixes/eventbus/Dispatcher"});
        for (Constant c : constants) cw.visitField(ACC_PRIVATE | ACC_STATIC | ACC_FINAL, c.field(), c.desc(), null, null).visitEnd();

        MethodVisitor mv = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        mv.visitCode();
        mv.visitMethodInsn(INVOKESTATIC, "java/lang/invoke/MethodHandles", "lookup", "()Ljava/lang/invoke/MethodHandles$Lookup;", false);
        mv.visitLdcInsn("_");
        mv.visitLdcInsn(Type.getType("[Ljava/lang/Object;"));
        mv.visitMethodInsn(INVOKESTATIC, "java/lang/invoke/MethodHandles", "classData",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;", false);
        mv.visitTypeInsn(CHECKCAST, "[Ljava/lang/Object;");
        mv.visitVarInsn(ASTORE, 0);
        for (int i = 0; i < constants.size(); i++) {
            Constant c = constants.get(i);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitLdcInsn(i);
            mv.visitInsn(AALOAD);
            mv.visitTypeInsn(CHECKCAST, c.desc().substring(1, c.desc().length() - 1));
            mv.visitFieldInsn(PUTSTATIC, CLASS_NAME, c.field(), c.desc());
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC, "dispatch", D_CHUNK, null, null);
        mv.visitCode();
        for (int t = 0; t < chunks.size(); t++) {
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKESTATIC, CLASS_NAME, "t" + t, D_CHUNK, false);
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        for (int t = 0; t < chunks.size(); t++) chunk(cw, "t" + t, chunks.get(t));
        cw.visitEnd();

        Object[] data = new Object[constants.size()];
        for (int i = 0; i < data.length; i++) data[i] = constants.get(i).value();
        MethodHandles.Lookup l = MethodHandles.lookup().defineHiddenClassWithClassData(cw.toByteArray(), data, true);
        return (Dispatcher) l.findConstructor(l.lookupClass(), MethodType.methodType(void.class)).invoke();
    }

    /** Locals: 0 event, 1 bus, 2 list, 3 index of the current listener, 4 the thrown exception. */
    private static void chunk(ClassWriter cw, String name, List<Step> steps) {
        MethodVisitor mv = cw.visitMethod(ACC_PRIVATE | ACC_STATIC, name, D_CHUNK, null, null);
        mv.visitCode();
        Label start = new Label(), end = new Label(), catchLabel = new Label();
        mv.visitTryCatchBlock(start, end, catchLabel, "java/lang/Throwable");
        mv.visitLdcInsn(steps.get(0).index());
        mv.visitVarInsn(ISTORE, 3);
        mv.visitLabel(start);
        for (Step p : steps) {
            mv.visitLdcInsn(p.index());
            mv.visitVarInsn(ISTORE, 3);
            if (p.kind() == Kind.CALL) {
                mv.visitFieldInsn(GETSTATIC, CLASS_NAME, "o" + p.index(), D_LISTENER);
                mv.visitVarInsn(ALOAD, 0);
                mv.visitMethodInsn(INVOKEINTERFACE, LISTENER, "invoke", D_INVOKE, true);
                continue;
            }
            // ASMEventHandler.invoke from 6.2.33: if (e.isCanceled() && !subInfo.receiveCanceled()) return;
            // if (filter != null && filter != ((IGenericEvent) e).getGenericType()) return; handler.invoke(e);
            Label skip = new Label();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKEVIRTUAL, EVENT, "isCanceled", "()Z", false);
            if (p.receivesCanceled()) mv.visitInsn(POP);
            else mv.visitJumpInsn(IFNE, skip);
            if (p.filter() != null) {
                mv.visitFieldInsn(GETSTATIC, CLASS_NAME, "f" + p.index(), D_TYPE);
                mv.visitVarInsn(ALOAD, 0);
                mv.visitTypeInsn(CHECKCAST, GENERIC_EVENT);
                mv.visitMethodInsn(INVOKEINTERFACE, GENERIC_EVENT, "getGenericType", "()Ljava/lang/reflect/Type;", true);
                mv.visitJumpInsn(IF_ACMPNE, skip);
            }
            mv.visitFieldInsn(GETSTATIC, CLASS_NAME, "m" + p.index(), D_LISTENER);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKEINTERFACE, LISTENER, "invoke", D_INVOKE, true);
            mv.visitLabel(skip);
        }
        mv.visitLabel(end);
        mv.visitInsn(RETURN);
        mv.visitLabel(catchLabel);
        mv.visitVarInsn(ASTORE, 4);
        mv.visitFieldInsn(GETSTATIC, CLASS_NAME, "errores", D_ERRORS);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitVarInsn(ILOAD, 3);
        mv.visitVarInsn(ALOAD, 4);
        mv.visitMethodInsn(INVOKEINTERFACE, EXCEPTION_HANDLER, "handleException",
                "(Lnet/minecraftforge/eventbus/api/IEventBus;L" + EVENT + ";[" + D_LISTENER + "ILjava/lang/Throwable;)V", true);
        mv.visitVarInsn(ALOAD, 4);
        mv.visitInsn(ATHROW);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
