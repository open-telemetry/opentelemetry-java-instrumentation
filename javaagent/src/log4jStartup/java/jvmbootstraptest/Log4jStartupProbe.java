/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Scope;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.ServiceLoader;
import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.async.AsyncLoggerContext;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.impl.ContextDataInjectorFactory;
import org.apache.logging.log4j.core.impl.LogEventFactory;
import org.apache.logging.log4j.core.impl.MutableLogEvent;
import org.apache.logging.log4j.core.util.ContextDataProvider;
import org.apache.logging.log4j.message.Message;
import org.apache.logging.log4j.spi.LoggerContext;
import org.apache.logging.log4j.spi.ReadOnlyThreadContextMap;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

public class Log4jStartupProbe {
  private static volatile boolean mainStarted;

  public static void main(String[] args) throws Exception {
    if (args.length == 2) {
      runWithSplitClassLoaders(args[0], args[1]);
    } else {
      mainStarted = true;
      CoreLogging.run(args[0]);
    }
  }

  private static void runWithSplitClassLoaders(String mapName, String coreJar) throws Exception {
    String injectorName = "jvmbootstraptest.Log4jStartupProbe$InheritedContextDataInjector";
    ClassLoader parent = Log4jStartupProbe.class.getClassLoader();
    URL[] urls = {
      new File(coreJar).toURI().toURL(),
      Log4jStartupProbe.class.getProtectionDomain().getCodeSource().getLocation()
    };
    try (URLClassLoader child =
        new URLClassLoader(urls, parent) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (!name.equals(injectorName)) {
              return super.loadClass(name, resolve);
            }
            Class<?> type = findLoadedClass(name);
            if (type == null) {
              type = findClass(name);
            }
            if (resolve) {
              resolveClass(type);
            }
            return type;
          }
        }) {
      if (parent.getResource("org/apache/logging/log4j/core/ContextDataInjector.class") != null
          || child.loadClass(injectorName).getSuperclass().getClassLoader() != parent) {
        throw new IllegalStateException(
            "Expected Log4j Core and the base injector in different loaders");
      }
      Thread thread = Thread.currentThread();
      ClassLoader original = thread.getContextClassLoader();
      thread.setContextClassLoader(child);
      mainStarted = true;
      try {
        Class<?> contextType = child.loadClass("org.apache.logging.log4j.core.LoggerContext");
        URI configuration = URI.create(System.getProperty("log4j2.configurationFile"));
        try (AutoCloseable context =
            (AutoCloseable)
                contextType
                    .getConstructor(String.class, Object.class, URI.class)
                    .newInstance("split-log4j", null, configuration)) {
          contextType.getMethod("start").invoke(context);
          Logger logger = ((LoggerContext) context).getLogger(Log4jStartupProbe.class.getName());
          run(mapName, logger);
        }
      } finally {
        thread.setContextClassLoader(original);
      }
    }
  }

  private static void run(String expectedMapClass, Logger logger) {
    if (System.getProperty("log4j2.contextSelector") != null
        && !logger.getClass().getName().equals("org.apache.logging.log4j.core.async.AsyncLogger")) {
      throw new IllegalStateException("Expected an AsyncLogger, got " + logger.getClass());
    }
    ReadOnlyThreadContextMap map = ThreadContext.getThreadContextMap();
    String mapClass = map == null ? "default" : map.getClass().getSimpleName();
    if (!mapClass.equals(expectedMapClass)) {
      throw new IllegalStateException(
          "Expected thread context map " + expectedMapClass + ", got " + mapClass);
    }
    logSpan(logger, "first span", true);
    logSpan(logger, "second span", false);
    logger.info("outside span");
  }

  @SuppressWarnings("SystemOut") // The parent test captures the probe's output.
  private static void logSpan(Logger logger, String name, boolean withApplicationSpanId) {
    Span span = GlobalOpenTelemetry.getTracer("log4j-startup-test").spanBuilder(name).startSpan();
    try {
      SpanContext context = span.getSpanContext();
      if (!context.isValid()) {
        throw new IllegalStateException("The probe did not get a valid span from the agent");
      }
      System.out.printf(
          "SPAN|%s|%s|%s%n",
          context.getTraceId(), context.getSpanId(), context.getTraceFlags().asHex());
      try (Scope ignored = span.makeCurrent();
          CloseableThreadContext.Instance threadContext =
              CloseableThreadContext.put("request", "application-value")) {
        logger.info(name);
        if (withApplicationSpanId) {
          try (CloseableThreadContext.Instance spanId =
              CloseableThreadContext.put("span_id", "application-span-id")) {
            logger.info("inside span with application span ID");
          }
        }
      }
    } finally {
      span.end();
    }
  }

  private Log4jStartupProbe() {}

  // Keep direct references to Log4j Core out of the API-only split-loader entry point.
  private static final class CoreLogging {
    private static void run(String mapName) {
      try {
        Logger logger = LogManager.getLogger(Log4jStartupProbe.class);
        if (Boolean.getBoolean("log4jStartup.disableAsyncThreadLocals")) {
          ((AsyncLoggerContext) LogManager.getContext(false)).setUseThreadLocals(false);
        }
        TestLogEventFactory factory = null;
        if (Boolean.getBoolean("log4jStartup.customFactory")) {
          factory = new TestLogEventFactory();
          ((org.apache.logging.log4j.core.Logger) logger).get().setLogEventFactory(factory);
        }
        Log4jStartupProbe.run(mapName, logger);
        if (factory != null && !factory.used) {
          throw new IllegalStateException("Expected the custom log event factory to be used");
        }
      } finally {
        LogManager.shutdown();
      }
    }

    private CoreLogging() {}
  }

  private static final class TestLogEventFactory implements LogEventFactory {
    private final ContextDataInjector injector = ContextDataInjectorFactory.createInjector();
    private final boolean useCustomInjector =
        ProviderAwareContextDataInjector.class
            .getName()
            .equals(System.getProperty("log4j2.ContextDataInjector"));
    private boolean used;

    @Override
    public LogEvent createEvent(
        String loggerName,
        Marker marker,
        String fqcn,
        Level level,
        Message message,
        List<Property> properties,
        Throwable throwable) {
      used = true;
      MutableLogEvent event = new MutableLogEvent();
      event.setLoggerName(loggerName);
      event.setMarker(marker);
      event.setLoggerFqcn(fqcn);
      event.setLevel(level);
      event.setMessage(message);
      event.setThrown(throwable);
      StringMap reusable = new SortedArrayStringMap();
      if (useCustomInjector) {
        // Exercise a call through the concrete injector type as well as the interface path below.
        event.setContextData(
            ((ProviderAwareContextDataInjector) injector).injectContextData(properties, reusable));
      } else {
        event.setContextData(injector.injectContextData(properties, reusable));
      }
      return event;
    }
  }

  public static class ProviderAwareContextDataInjector implements ContextDataInjector {
    private final ServiceLoader<ContextDataProvider> providers =
        ServiceLoader.load(ContextDataProvider.class, ContextDataProvider.class.getClassLoader());

    @Override
    public StringMap injectContextData(List<Property> properties, StringMap reusable) {
      StringMap contextData = new SortedArrayStringMap(ThreadContext.getImmutableContext());
      for (ContextDataProvider provider : providers) {
        provider.supplyContextData().forEach(contextData::putValue);
      }
      contextData.freeze();
      return contextData;
    }

    @Override
    @SuppressWarnings("deprecation") // Required by the Log4j ContextDataInjector interface.
    public ReadOnlyStringMap rawContextData() {
      return new SortedArrayStringMap(ThreadContext.getImmutableContext());
    }
  }

  public static class InheritedContextDataInjector extends ContextDataInjectorBase
      implements ContextDataInjector {}

  public static class ContextDataInjectorBase {
    private final boolean createdBeforeMain = !mainStarted;

    public StringMap injectContextData(List<Property> properties, StringMap reusable) {
      StringMap contextData = new SortedArrayStringMap();
      ThreadContext.getImmutableContext().forEach(contextData::putValue);
      contextData.putValue("injector.created.before.main", Boolean.toString(createdBeforeMain));
      return contextData;
    }

    public ReadOnlyStringMap rawContextData() {
      StringMap contextData = new SortedArrayStringMap();
      ThreadContext.getImmutableContext().forEach(contextData::putValue);
      return contextData;
    }
  }
}
