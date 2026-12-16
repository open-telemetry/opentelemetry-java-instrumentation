/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.instrumentation.indy;

import static java.util.Arrays.asList;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.SEVERE;

import io.opentelemetry.javaagent.bootstrap.AdviceBootstrapDispatcher;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.MutableCallSite;
import java.lang.reflect.Method;
import java.security.PrivilegedAction;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.utility.JavaConstant;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Byte Buddy dispatches {@linkplain Advice.OnMethodEnter#inline() non-inline advice} through an
 * {@code invokedynamic} instruction configured via {@link
 * Advice.WithCustomMapping#bootstrap(java.lang.reflect.Method)}.
 *
 * <p>The module installer registers a transformer that initializes the {@link
 * InstrumentationModuleClassLoader} and installs the instrumentation module during class
 * transformation. On first execution of the {@code invokedynamic} instruction, the JVM links the
 * call site through {@link AdviceBootstrapDispatcher}, which delegates to {@link #bootstrap}. The
 * bootstrap method looks up the existing loader and returns a {@link CallSite} targeting the advice
 * method.
 *
 * <pre>
 *
 *   Bootstrap CL ←──────────────────────────── Agent CL
 *       ↑ └─────── AdviceBootstrapDispatcher ─ ↑ ──→ └────────────── {@link AdviceBootstrap#bootstrap}
 *     Ext/Platform CL               ↑          │                        ╷
 *       ↑                           ╷          │                        ↓
 *     System CL                     ╷          │          {@link InstrumentationClassLoaderRegistry#getInstrumentationClassLoader(String, ClassLoader)}
 *       ↑                           ╷          │                        ╷
 *     Common               linking of CallSite │                        ╷
 *     ↑    ↑             (on first invocation) │                        ╷
 * WebApp1  WebApp2                  ╷          │                     looks up
 *          ↑ - InstrumentedClass    ╷          │                        ╷
 *          │                ╷       ╷          │                        ╷
 *          │                INVOKEDYNAMIC      │                        ↓
 *          └────────────────┼──────────────────{@link InstrumentationModuleClassLoader} (initialized during transformation)
 *                           └╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶╶→├ AdviceClass
 *                                                  ├ AdviceHelper
 *                                                  └ {@link LookupExposer}
 *
 * Legend:
 *  ╶╶→ method calls
 *  ──→ class loader parent/child relationships
 * </pre>
 */
public class AdviceBootstrap {

  private static final Logger logger = Logger.getLogger(AdviceBootstrap.class.getName());

  private static final Method bootstrapMethod;

  static {
    try {
      bootstrapMethod =
          AdviceBootstrapDispatcher.class.getMethod(
              "bootstrap",
              MethodHandles.Lookup.class,
              String.class,
              MethodType.class,
              Object[].class);

      MethodType bootstrapMethodType =
          MethodType.methodType(
              CallSite.class,
              MethodHandles.Lookup.class,
              String.class,
              MethodType.class,
              Object[].class);

      AdviceBootstrapDispatcher.init(
          MethodHandles.lookup()
              .findStatic(AdviceBootstrap.class, "bootstrap", bootstrapMethodType));

      AdviceBootstrapState.initialize();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private AdviceBootstrap() {}

  public static Method getBootstrapMethod() {
    return bootstrapMethod;
  }

  @Nullable
  @SuppressWarnings({"unused", "removal"}) // SecurityManager and AccessController are deprecated
  private static CallSite bootstrap(
      MethodHandles.Lookup lookup,
      String adviceMethodName,
      MethodType adviceMethodType,
      Object[] args) {

    if (System.getSecurityManager() == null) {
      return internalBootstrap(lookup, adviceMethodName, adviceMethodType, args);
    }

    // callsite resolution needs privileged access to call Class#getClassLoader() and
    // MethodHandles$Lookup#findStatic
    return java.security.AccessController.doPrivileged(
        // using an anonymous class here instead of lambda because using a lambda here could trigger
        // a nested bootstrap call from lambda instrumentation which could lead to stack overflow
        new PrivilegedAction<CallSite>() {
          @Override
          @Nullable
          public CallSite run() {
            return internalBootstrap(lookup, adviceMethodName, adviceMethodType, args);
          }
        });
  }

  @Nullable
  private static CallSite internalBootstrap(
      MethodHandles.Lookup lookup,
      String adviceMethodName,
      MethodType adviceMethodType,
      Object[] args) {
    try {
      // See the createBootstrapArgumentResolverFactory method for the argument definitions
      return bootstrapAdvice(
          lookup,
          adviceMethodName,
          adviceMethodType,
          (String) args[0],
          (String) args[1],
          (String) args[2]);
    } catch (Exception e) {
      logger.log(SEVERE, e.getMessage(), e);
      return null;
    }
  }

  private static CallSite bootstrapAdvice(
      MethodHandles.Lookup lookup,
      String adviceMethodName,
      MethodType callSiteMethodType,
      String moduleClassName,
      String adviceMethodDescriptor,
      String adviceClassName)
      throws NoSuchMethodException, IllegalAccessException, ClassNotFoundException {
    try (AdviceBootstrapState nestedState =
        AdviceBootstrapState.enter(
            lookup.lookupClass(),
            moduleClassName,
            adviceClassName,
            adviceMethodName,
            adviceMethodDescriptor)) {
      if (nestedState.isNestedInvocation()) {
        // avoid re-entrancy and stack overflow errors, which may happen when bootstrapping an
        // instrumentation that also gets triggered during the bootstrap
        // for example, adding correlation ids to the thread context when executing logger.debug.
        MutableCallSite mutableCallSite = nestedState.getMutableCallSite();
        if (mutableCallSite == null) {
          mutableCallSite =
              new MutableCallSite(
                  AdviceBootstrapDispatcher.generateNoopMethodHandle(callSiteMethodType));
          nestedState.initMutableCallSite(mutableCallSite);
        }
        return mutableCallSite;
      }

      InstrumentationModuleClassLoader instrumentationClassLoader =
          InstrumentationClassLoaderRegistry.getInstrumentationClassLoader(
              moduleClassName, lookup.lookupClass().getClassLoader());

      // Advices are not inlined. They are loaded as normal classes by the
      // InstrumentationModuleClassLoader and invoked via a method call from the instrumented method
      Class<?> adviceClass = instrumentationClassLoader.loadClass(adviceClassName);
      MethodType actualAdviceMethodType =
          MethodType.fromMethodDescriptorString(adviceMethodDescriptor, instrumentationClassLoader);

      MethodHandle methodHandle =
          instrumentationClassLoader
              .getLookup()
              .findStatic(adviceClass, adviceMethodName, actualAdviceMethodType)
              .asType(callSiteMethodType);

      MutableCallSite nestedBootstrapCallSite = nestedState.getMutableCallSite();
      if (nestedBootstrapCallSite != null) {
        // There have been nested bootstrapping attempts
        // Update the callsite of those to run the actual instrumentation
        logger.log(
            FINE,
            "Fixing nested instrumentation invokedynamic instruction bootstrapping for instrumented"
                + " class {0} and advice {1}.{2}, the instrumentation should be active now",
            new Object[] {lookup.lookupClass().getName(), adviceClassName, adviceMethodName});
        nestedBootstrapCallSite.setTarget(methodHandle);
        MutableCallSite.syncAll(new MutableCallSite[] {nestedBootstrapCallSite});
        return nestedBootstrapCallSite;
      } else {
        return new ConstantCallSite(methodHandle);
      }
    }
  }

  public static Advice.BootstrapArgumentResolver.Factory createBootstrapArgumentResolverFactory(
      InstrumentationModule instrumentationModule) {
    String moduleClassName = instrumentationModule.getClass().getName();
    return (adviceMethod, exit) ->
        (instrumentedType, instrumentedMethod) ->
            asList(
                JavaConstant.Simple.ofLoaded(moduleClassName),
                JavaConstant.Simple.ofLoaded(adviceMethod.getDescriptor()),
                JavaConstant.Simple.ofLoaded(adviceMethod.getDeclaringType().getName()));
  }

  /** Emit invokedynamic instruction that will call the given helper class static method. */
  public static void emitHelperStaticCall(
      MethodVisitor mv,
      String name,
      String descriptor,
      Class<?> instrumentationModule,
      String helperClassDotName) {
    mv.visitInvokeDynamicInsn(
        name,
        descriptor,
        new Handle(
            Opcodes.H_INVOKESTATIC,
            Type.getInternalName(AdviceBootstrapDispatcher.class),
            "bootstrap",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;",
            false),
        instrumentationModule.getName(),
        descriptor,
        helperClassDotName);
  }
}
