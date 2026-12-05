/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling;

import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.instrumentation.api.internal.ServiceLoaderUtil;
import io.opentelemetry.instrumentation.api.internal.cache.weaklockfree.WeakConcurrentMapCleaner;
import io.opentelemetry.javaagent.bootstrap.AgentInitializer;
import io.opentelemetry.javaagent.bootstrap.AgentStarter;
import io.opentelemetry.javaagent.bootstrap.ApplicationSpanHolder;
import io.opentelemetry.javaagent.bootstrap.FiberContextStorage;
import io.opentelemetry.javaagent.extension.instrumentation.internal.AsmApi;
import io.opentelemetry.javaagent.tooling.config.EarlyInitAgentConfig;
import java.io.File;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.security.ProtectionDomain;
import java.util.ServiceLoader;
import javax.annotation.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Main entry point into code that is running inside agent class loader, used reflectively from
 * {@code io.opentelemetry.javaagent.bootstrap.AgentInitializer}.
 */
public class AgentStarterImpl implements AgentStarter {
  private final Instrumentation instrumentation;
  private final File javaagentFile;
  private final boolean isSecurityManagerSupportEnabled;
  @Nullable private ClassLoader extensionClassLoader;

  public AgentStarterImpl(
      Instrumentation instrumentation,
      File javaagentFile,
      boolean isSecurityManagerSupportEnabled) {
    this.instrumentation = instrumentation;
    this.javaagentFile = javaagentFile;
    this.isSecurityManagerSupportEnabled = isSecurityManagerSupportEnabled;
  }

  @Override
  public boolean delayStart() {
    LaunchHelperClassFileTransformer transformer = new LaunchHelperClassFileTransformer();
    instrumentation.addTransformer(transformer, true);

    try {
      Class<?> clazz = Class.forName("sun.launcher.LauncherHelper", false, null);
      if (transformer.transformed) {
        // LauncherHelper was loaded and got transformed
        return transformer.hookInserted;
      }
      // LauncherHelper was already loaded before we set up transformer
      instrumentation.retransformClasses(clazz);
      return transformer.hookInserted;
    } catch (ClassNotFoundException | UnmodifiableClassException ignored) {
      return false;
    } finally {
      instrumentation.removeTransformer(transformer);
    }
  }

  @Override
  public void start() {
    installTransformers();

    extensionClassLoader = createExtensionClassLoader(getClass().getClassLoader());
    // allows loading instrumenter customizers from agent and extensions
    ServiceLoaderUtil.setLoadFunction(clazz -> ServiceLoader.load(clazz, extensionClassLoader));

    String loggerImplementationName = EarlyInitAgentConfig.get().getLogging();
    // default to the built-in stderr slf4j-simple logger
    if (loggerImplementationName == null) {
      loggerImplementationName = "simple";
    }

    LoggingCustomizer loggingCustomizer = null;
    for (LoggingCustomizer customizer :
        ServiceLoader.load(LoggingCustomizer.class, extensionClassLoader)) {
      if (customizer.name().equalsIgnoreCase(loggerImplementationName)) {
        loggingCustomizer = customizer;
        break;
      }
    }
    // unsupported logger implementation; defaulting to noop
    if (loggingCustomizer == null) {
      logUnrecognizedLoggerImplWarning(loggerImplementationName);
      loggingCustomizer = new NoopLoggingCustomizer();
    }

    Throwable startupError = null;
    try {
      loggingCustomizer.init();
      EarlyInitAgentConfig.get().logEarlyConfigErrorsIfAny();
      ExtensionClassLoader.logExtensionLoadingMessages();

      // start cleaner first so weak refs created during bytebuddy install get cleaned up
      WeakConcurrentMapCleaner.start();
      AgentInstaller.installBytebuddyAgent(instrumentation, extensionClassLoader);
    } catch (Throwable t) {
      // this is logged below and not rethrown to avoid logging it twice
      startupError = t;
    }
    if (startupError == null) {
      loggingCustomizer.onStartupSuccess();
    } else {
      loggingCustomizer.onStartupFailure(startupError);
    }
  }

  private void installTransformers() {
    if (EarlyInitAgentConfig.get().isEnabled()) {
      // Install outside the finalized agent wrapper chain, even if an SDK customizer initializes
      // it.
      installFiberStorageTransformer(instrumentation);
    }
    // prevents loading InetAddressResolverProvider SPI before agent has started
    // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/7130
    // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/10921
    instrumentation.addTransformer(new InetAddressClassFileTransformer(), true);
    // JDK 26 prints a warning when the value of final field is changed with reflection. Here we
    // remove the final modifier from the "transformations" field of ByteBuddy's
    // AgentBuilder.Default class to avoid that warning, as we change that field in
    // AgentBuilderUtil.
    instrumentation.addTransformer(new AgentBuilderDefaultClassFileTransformer(), true);
    // transforms Thread getContextClassLoader and setContextClassLoader calls in
    // io.opentelemetry.sdk.metrics.internal.state.CallbackRegistration to use doPrivileged so that
    // security manager wouldn't deny these calls
    instrumentation.addTransformer(new CallbackRegistrationClassFileTransformer(), true);
    // transforms SdkSpan in agent class loader and PropagatedSpan in boot loader by adding them an
    // extra field that can be used to store the application span
    instrumentation.addTransformer(new SdkSpanClassFileTransformer(), true);
  }

  /** Installs fiber storage before agent context storage can be initialized. */
  public static void installFiberStorageTransformer(Instrumentation instrumentation) {
    instrumentation.addTransformer(new FiberStorageClassFileTransformer(instrumentation));
  }

  private static class FiberStorageClassFileTransformer implements ClassFileTransformer {
    private final Instrumentation instrumentation;
    @Nullable private final ClassLoader storageLoader = ContextStorage.class.getClassLoader();
    private final String storageType = Type.getInternalName(ContextStorage.class);
    private final String lazyStorage =
        storageType.substring(0, storageType.lastIndexOf('/') + 1) + "LazyStorage";
    private final String fiberStorage = Type.getInternalName(FiberContextStorage.class);
    private final String storageDescriptor = "L" + storageType + ";";

    private FiberStorageClassFileTransformer(Instrumentation instrumentation) {
      this.instrumentation = instrumentation;
    }

    @Nullable
    @Override
    public byte[] transform(
        ClassLoader loader,
        String className,
        Class<?> classBeingRedefined,
        ProtectionDomain protectionDomain,
        byte[] classfileBuffer) {
      if (loader != storageLoader || !lazyStorage.equals(className)) {
        return null;
      }
      instrumentation.removeTransformer(this);
      ClassReader reader = new ClassReader(classfileBuffer);
      ClassWriter writer = new ClassWriter(reader, 0);
      ClassVisitor visitor =
          new ClassVisitor(AsmApi.VERSION, writer) {
            @Override
            public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
              MethodVisitor visitor =
                  super.visitMethod(access, name, descriptor, signature, exceptions);
              if (!"<clinit>".equals(name)) {
                return visitor;
              }
              return new MethodVisitor(api, visitor) {
                @Override
                public void visitFieldInsn(
                    int opcode, String owner, String name, String descriptor) {
                  if (opcode == Opcodes.PUTSTATIC
                      && owner.equals(lazyStorage)
                      && name.equals("storage")
                      && descriptor.equals(storageDescriptor)) {
                    super.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        fiberStorage,
                        "wrap",
                        "(" + storageDescriptor + ")" + storageDescriptor,
                        false);
                  }
                  super.visitFieldInsn(opcode, owner, name, descriptor);
                }
              };
            }
          };
      reader.accept(visitor, 0);
      return writer.toByteArray();
    }
  }

  @SuppressWarnings("SystemOut")
  private static void logUnrecognizedLoggerImplWarning(String loggerImplementationName) {
    System.err.println(
        "Unrecognized value of 'otel.javaagent.logging': '"
            + loggerImplementationName
            + "'. The agent will use the no-op implementation.");
  }

  @Nullable
  @Override
  public ClassLoader getExtensionClassLoader() {
    return extensionClassLoader;
  }

  private ClassLoader createExtensionClassLoader(ClassLoader agentClassLoader) {
    return ExtensionClassLoader.getInstance(
        agentClassLoader, javaagentFile, isSecurityManagerSupportEnabled);
  }

  private static class LaunchHelperClassFileTransformer implements ClassFileTransformer {
    boolean hookInserted = false;
    boolean transformed = false;

    @Nullable
    @Override
    public byte[] transform(
        ClassLoader loader,
        String className,
        Class<?> classBeingRedefined,
        ProtectionDomain protectionDomain,
        byte[] classfileBuffer) {
      if (!"sun/launcher/LauncherHelper".equals(className)) {
        return null;
      }
      transformed = true;
      ClassReader cr = new ClassReader(classfileBuffer);
      ClassWriter cw = new ClassWriter(cr, 0);
      ClassVisitor cv =
          new ClassVisitor(AsmApi.VERSION, cw) {
            @Override
            public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
              MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
              if ("checkAndLoadMain".equals(name)) {
                return new MethodVisitor(api, mv) {
                  @Override
                  public void visitCode() {
                    super.visitCode();
                    hookInserted = true;
                    mv.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        Type.getInternalName(AgentInitializer.class),
                        "delayedStartHook",
                        "()V",
                        false);
                  }
                };
              }
              return mv;
            }
          };
      cr.accept(cv, 0);

      return hookInserted ? cw.toByteArray() : null;
    }
  }

  private static class InetAddressClassFileTransformer implements ClassFileTransformer {
    boolean hookInserted = false;

    @Nullable
    @Override
    public byte[] transform(
        ClassLoader loader,
        String className,
        Class<?> classBeingRedefined,
        ProtectionDomain protectionDomain,
        byte[] classfileBuffer) {
      if (!"java/net/InetAddress".equals(className)) {
        return null;
      }
      ClassReader cr = new ClassReader(classfileBuffer);
      ClassWriter cw = new ClassWriter(cr, 0);
      ClassVisitor cv =
          new ClassVisitor(AsmApi.VERSION, cw) {
            @Override
            public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
              MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
              if (!"resolver".equals(name)) {
                return mv;
              }
              return new MethodVisitor(api, mv) {
                @Override
                public void visitMethodInsn(
                    int opcode,
                    String ownerClassName,
                    String methodName,
                    String descriptor,
                    boolean isInterface) {
                  super.visitMethodInsn(
                      opcode, ownerClassName, methodName, descriptor, isInterface);
                  // rewrite Vm.isBooted() to AgentInitializer.isAgentStarted(Vm.isBooted())
                  if ("jdk/internal/misc/VM".equals(ownerClassName)
                      && "isBooted".equals(methodName)) {
                    super.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        Type.getInternalName(AgentInitializer.class),
                        "isAgentStarted",
                        "(Z)Z",
                        false);
                    hookInserted = true;
                  }
                }
              };
            }
          };

      cr.accept(cv, 0);

      return hookInserted ? cw.toByteArray() : null;
    }
  }

  private static class AgentBuilderDefaultClassFileTransformer implements ClassFileTransformer {

    @Nullable
    @Override
    public byte[] transform(
        ClassLoader loader,
        String className,
        Class<?> classBeingRedefined,
        ProtectionDomain protectionDomain,
        byte[] classfileBuffer) {
      if (loader != getClass().getClassLoader()
          || !"net/bytebuddy/agent/builder/AgentBuilder$Default".equals(className)) {
        return null;
      }
      ClassReader cr = new ClassReader(classfileBuffer);
      ClassWriter cw = new ClassWriter(cr, 0);
      ClassVisitor cv =
          new ClassVisitor(AsmApi.VERSION, cw) {
            @Override
            public FieldVisitor visitField(
                int access, String name, String descriptor, String signature, Object value) {
              // remove final modifier
              if ("transformations".equals(name) && (access & Opcodes.ACC_FINAL) != 0) {
                access &= ~Opcodes.ACC_FINAL;
              }
              return super.visitField(access, name, descriptor, signature, value);
            }
          };

      cr.accept(cv, 0);

      return cw.toByteArray();
    }
  }

  private static class CallbackRegistrationClassFileTransformer implements ClassFileTransformer {

    @Nullable
    @Override
    public byte[] transform(
        ClassLoader loader,
        String className,
        Class<?> classBeingRedefined,
        ProtectionDomain protectionDomain,
        byte[] classfileBuffer) {
      if (loader != getClass().getClassLoader()
          || !"io/opentelemetry/sdk/metrics/internal/state/CallbackRegistration"
              .equals(className)) {
        return null;
      }
      ClassReader cr = new ClassReader(classfileBuffer);
      ClassWriter cw = new ClassWriter(cr, 0);
      ClassVisitor cv =
          new ClassVisitor(AsmApi.VERSION, cw) {
            @Override
            public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
              MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
              if (!"invokeCallback".equals(name) && !"<init>".equals(name)) {
                return mv;
              }
              return new MethodVisitor(api, mv) {
                @Override
                public void visitMethodInsn(
                    int opcode,
                    String ownerClassName,
                    String methodName,
                    String descriptor,
                    boolean isInterface) {
                  if ("getContextClassLoader".equals(methodName)
                      && Type.getInternalName(Thread.class).equals(ownerClassName)) {
                    super.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        Type.getInternalName(Utils.class),
                        "getContextClassLoader",
                        "("
                            + Type.getDescriptor(Thread.class)
                            + ")"
                            + Type.getDescriptor(ClassLoader.class),
                        false);
                  } else if ("setContextClassLoader".equals(methodName)
                      && Type.getInternalName(Thread.class).equals(ownerClassName)) {
                    super.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        Type.getInternalName(Utils.class),
                        "setContextClassLoader",
                        "("
                            + Type.getDescriptor(Thread.class)
                            + Type.getDescriptor(ClassLoader.class)
                            + ")V",
                        false);
                  } else {
                    super.visitMethodInsn(
                        opcode, ownerClassName, methodName, descriptor, isInterface);
                  }
                }
              };
            }
          };

      cr.accept(cv, 0);

      return cw.toByteArray();
    }
  }

  private static class SdkSpanClassFileTransformer implements ClassFileTransformer {

    @Nullable
    @Override
    public byte[] transform(
        ClassLoader loader,
        String className,
        Class<?> classBeingRedefined,
        ProtectionDomain protectionDomain,
        byte[] classfileBuffer) {
      // applies to SdkSpan in agent class loader and PropagatedSpan in boot loader
      if (!((loader == getClass().getClassLoader()
              && "io/opentelemetry/sdk/trace/SdkSpan".equals(className))
          || (loader == null && "io/opentelemetry/api/trace/PropagatedSpan".equals(className)))) {
        return null;
      }
      ClassReader cr = new ClassReader(classfileBuffer);
      ClassWriter cw = new ClassWriter(cr, 0);
      ClassVisitor cv =
          new ClassVisitor(AsmApi.VERSION, cw) {

            @Override
            public void visit(
                int version,
                int access,
                String name,
                String signature,
                String superName,
                String[] interfaces) {
              // add ApplicationSpanHolder interface
              if (interfaces == null) {
                interfaces = new String[1];
              } else {
                String[] newInterfaces = new String[interfaces.length + 1];
                System.arraycopy(interfaces, 0, newInterfaces, 0, interfaces.length);
                interfaces = newInterfaces;
              }
              interfaces[interfaces.length - 1] = Type.getInternalName(ApplicationSpanHolder.class);
              super.visit(version, access, name, signature, superName, interfaces);
            }

            @Override
            public void visitEnd() {
              visitField(
                  Opcodes.ACC_PRIVATE | Opcodes.ACC_VOLATILE | Opcodes.ACC_SYNTHETIC,
                  "__applicationSpan",
                  "Ljava/lang/Object;",
                  null,
                  null);

              // generate getter
              {
                MethodVisitor mv =
                    super.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                        "getApplicationSpan",
                        "()Ljava/lang/Object;",
                        null,
                        null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(
                    Opcodes.GETFIELD, className, "__applicationSpan", "Ljava/lang/Object;");
                mv.visitInsn(Opcodes.ARETURN);
                mv.visitMaxs(1, 1);
                mv.visitEnd();
              }
              // generate setter
              {
                MethodVisitor mv =
                    super.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                        "setApplicationSpan",
                        "(Ljava/lang/Object;)V",
                        null,
                        null);
                mv.visitCode();
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitFieldInsn(
                    Opcodes.PUTFIELD, className, "__applicationSpan", "Ljava/lang/Object;");
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(2, 2);
                mv.visitEnd();
              }
              super.visitEnd();
            }
          };

      cr.accept(cv, 0);

      return cw.toByteArray();
    }
  }
}
