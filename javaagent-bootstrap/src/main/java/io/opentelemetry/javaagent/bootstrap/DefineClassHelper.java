/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import io.opentelemetry.instrumentation.api.internal.Initializer;
import java.nio.ByteBuffer;
import javax.annotation.Nullable;

public class DefineClassHelper {

  /** Helper class for {@code ClassLoader.defineClass} callbacks. */
  public interface Handler {
    @Nullable
    DefineClassContext beforeDefineClass(
        ClassLoader classLoader, String className, byte[] classBytes, int offset, int length);

    DefineClassContext beforeDefineLambdaClass(Class<?> lambdaInterface);

    void afterDefineClass(@Nullable DefineClassContext context);

    /** Context returned from {@code beforeDefineClass} and passed to {@code afterDefineClass}. */
    interface DefineClassContext {
      void exit();
    }
  }

  private static volatile Handler handler;

  @Nullable
  public static Handler.DefineClassContext beforeDefineClass(
      ClassLoader classLoader, String className, byte[] classBytes, int offset, int length) {
    return handler.beforeDefineClass(classLoader, className, classBytes, offset, length);
  }

  @Nullable
  public static Handler.DefineClassContext beforeDefineClass(
      ClassLoader classLoader, String className, ByteBuffer byteBuffer) {
    // see how ClassLoader handles ByteBuffer
    // https://github.com/openjdk/jdk11u/blob/487c3344fee3502b4843e7e11acceb77ad16100c/src/java.base/share/classes/java/lang/ClassLoader.java#L1095
    int length = byteBuffer.remaining();
    if (byteBuffer.hasArray()) {
      return beforeDefineClass(
          classLoader,
          className,
          byteBuffer.array(),
          byteBuffer.position() + byteBuffer.arrayOffset(),
          length);
    } else {
      byte[] classBytes = new byte[length];
      // Unlike the JDK implementation, read a duplicate so this pre-definition inspection preserves
      // the application's buffer position for the actual class-definition call.
      byteBuffer.duplicate().get(classBytes);
      return beforeDefineClass(classLoader, className, classBytes, 0, length);
    }
  }

  public static Handler.DefineClassContext beforeDefineLambdaClass(Class<?> lambdaInterface) {
    return handler.beforeDefineLambdaClass(lambdaInterface);
  }

  public static void afterDefineClass(@Nullable Handler.DefineClassContext context) {
    handler.afterDefineClass(context);
  }

  /**
   * Sets the {@link Handler} with callbacks to execute when {@code ClassLoader.defineClass} is
   * called.
   */
  @Initializer
  public static void internalSetHandler(Handler handler) {
    if (DefineClassHelper.handler != null) {
      // Only possible by misuse of this API, just ignore.
      return;
    }
    DefineClassHelper.handler = handler;
  }

  /**
   * Only for testing. In contrast to {@link #internalSetHandler(Handler)} allows replacing the
   * handler if it already has been set.
   *
   * @param handler the handler to set
   * @return the previously active handler
   */
  // only used by tests
  @Initializer
  public static Handler internalSetHandlerForTests(Handler handler) {
    Handler oldHandler = DefineClassHelper.handler;
    DefineClassHelper.handler = handler;
    return oldHandler;
  }

  private DefineClassHelper() {}
}
