package com.heihun.build;

import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import com.android.build.api.instrumentation.InstrumentationParameters;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Only OCR dependency calls are redirected. DexKit and host classes are untouched. */
public abstract class OcrNativeLoadVisitorFactory implements AsmClassVisitorFactory<InstrumentationParameters.None> {
    @Override public boolean isInstrumentable(ClassData data) {
        String name = data.getClassName();
        return name.equals("ai.onnxruntime.OnnxRuntime") ||
                name.startsWith("com.googlecode.tesseract.android.") ||
                name.startsWith("com.googlecode.leptonica.android.");
    }

    @Override public ClassVisitor createClassVisitor(ClassContext context, ClassVisitor next) {
        return new ClassVisitor(Opcodes.ASM9, next) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                       String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
                    @Override public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
                        if (opcode == Opcodes.INVOKESTATIC && owner.equals("java/lang/System") &&
                                method.equals("loadLibrary") && desc.equals("(Ljava/lang/String;)V")) {
                            super.visitMethodInsn(opcode, "com/heihun/pixivplus/core/imagetranslate/OcrRuntime", method, desc, false);
                        } else {
                            super.visitMethodInsn(opcode, owner, method, desc, itf);
                        }
                    }
                };
            }
        };
    }
}
