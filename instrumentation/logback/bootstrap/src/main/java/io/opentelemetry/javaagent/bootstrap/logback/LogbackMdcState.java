/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.logback;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;

/**
 * Coordinates original-MDC reads during Java agent log export.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class LogbackMdcState {

  private static final ScopedThreadValue<Object> suppressMdcEnrichment = new ScopedThreadValue<>();
  private static final ScopedThreadValue<Dispatch> currentDispatch = new ScopedThreadValue<>();

  public static ScopedThreadValue<Object> suppressMdcEnrichment() {
    return suppressMdcEnrichment;
  }

  public static ScopedThreadValue<Dispatch> currentDispatch() {
    return currentDispatch;
  }

  public static boolean isCompatibleReturnType(
      String returnTypeName, ClassLoader classLoader, Object mdc) throws ClassNotFoundException {
    if (returnTypeName.equals(Map.class.getName())
        || returnTypeName.equals(Object.class.getName())) {
      return true;
    }
    if (returnTypeName.equals(HashMap.class.getName()) && mdc instanceof HashMap) {
      return true;
    }
    return Class.forName(returnTypeName, false, classLoader).isInstance(mdc);
  }

  /** State owned only by the originating thread's synchronous appender dispatch. */
  public static final class Dispatch {
    private final Object event;
    private final Context context;
    @Nullable private Map<String, String> mdc;
    @Nullable private Map<String, String> applicationMdc;
    @Nullable private BiConsumer<String, String> enrichmentWriter;
    @Nullable private MdcPublisher mdcPublisher;
    private boolean mdcInitialized;
    private boolean failed;
    private boolean enriched;
    // Each module tracks nesting independently because their advice can execute in either order.
    private int captureGetterDepth;
    private int enrichmentGetterDepth;

    public Dispatch(Object event, Context context) {
      this.event = event;
      this.context = context;
    }

    public boolean isFor(Object event) {
      return this.event == event;
    }

    public Context getContext() {
      return context;
    }

    public void enterCaptureGetter() {
      captureGetterDepth++;
    }

    public boolean exitCaptureGetter() {
      return --captureGetterDepth == 0;
    }

    public void enterEnrichmentGetter() {
      enrichmentGetterDepth++;
    }

    public boolean exitEnrichmentGetter() {
      return --enrichmentGetterDepth == 0;
    }

    @Nullable
    public Map<String, String> getMdc() {
      return mdc;
    }

    public void setMdc(
        Map<String, String> mdc,
        Map<String, String> applicationMdc,
        BiConsumer<String, String> enrichmentWriter) {
      this.mdc = mdc;
      this.applicationMdc = applicationMdc;
      this.enrichmentWriter = enrichmentWriter;
    }

    public void markMdcInitialized() {
      mdcInitialized = true;
    }

    public boolean isMdcInitialized() {
      return mdcInitialized;
    }

    public void setMdcPublisher(MdcPublisher mdcPublisher) {
      this.mdcPublisher = mdcPublisher;
    }

    public void publishMdc() throws Throwable {
      if (mdcPublisher != null) {
        mdcPublisher.publish();
      }
    }

    @Nullable
    public Map<String, String> getApplicationMdc() {
      return applicationMdc;
    }

    public interface MdcPublisher {
      void publish() throws Throwable;
    }

    public void putEnrichment(String key, String value) {
      if (enrichmentWriter != null) {
        enrichmentWriter.accept(key, value);
      } else {
        fail();
      }
    }

    public void fail() {
      failed = true;
    }

    public boolean hasFailed() {
      return failed;
    }

    public boolean isEnriched() {
      return enriched;
    }

    public void markEnriched() {
      enriched = true;
    }
  }

  /** Detached MDC retained on an event after synchronous appender dispatch. */
  public static final class EventState {
    private final Map<String, String> mdc;

    public EventState(Map<String, String> mdc) {
      this.mdc = mdc;
    }

    public Map<String, String> getMdc() {
      return mdc;
    }
  }

  private LogbackMdcState() {}
}
