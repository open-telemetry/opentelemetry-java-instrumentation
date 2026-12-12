/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling;

import static io.opentelemetry.javaagent.tooling.OpenTelemetryInstaller.installOpenTelemetrySdk;
import static io.opentelemetry.javaagent.tooling.SafeServiceLoader.load;
import static io.opentelemetry.javaagent.tooling.SafeServiceLoader.loadOrdered;
import static io.opentelemetry.javaagent.tooling.Utils.getResourceName;
import static java.util.Collections.emptyList;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.SEVERE;
import static net.bytebuddy.matcher.ElementMatchers.any;
import static net.bytebuddy.matcher.ElementMatchers.none;

import io.opentelemetry.common.ComponentLoader;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.EmbeddedInstrumentationProperties;
import io.opentelemetry.javaagent.bootstrap.AgentClassLoader;
import io.opentelemetry.javaagent.bootstrap.BootstrapPackagePrefixesHolder;
import io.opentelemetry.javaagent.bootstrap.DefineClassHelper;
import io.opentelemetry.javaagent.bootstrap.InstrumentedTaskClasses;
import io.opentelemetry.javaagent.bootstrap.LambdaTransformer;
import io.opentelemetry.javaagent.bootstrap.LambdaTransformerHolder;
import io.opentelemetry.javaagent.bootstrap.http.HttpServerResponseCustomizer;
import io.opentelemetry.javaagent.bootstrap.http.HttpServerResponseCustomizerHolder;
import io.opentelemetry.javaagent.bootstrap.http.HttpServerResponseMutator;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import io.opentelemetry.javaagent.bootstrap.internal.sqlcommenter.SqlCommenterCustomizer;
import io.opentelemetry.javaagent.bootstrap.internal.sqlcommenter.SqlCommenterCustomizerHolder;
import io.opentelemetry.javaagent.extension.AgentListener;
import io.opentelemetry.javaagent.extension.ignore.IgnoredTypesConfigurer;
import io.opentelemetry.javaagent.extension.instrumentation.internal.AgentDistributionConfig;
import io.opentelemetry.javaagent.extension.instrumentation.internal.EarlyInstrumentationModule;
import io.opentelemetry.javaagent.tooling.asyncannotationsupport.WeakRefAsyncOperationEndStrategies;
import io.opentelemetry.javaagent.tooling.bootstrap.BootstrapPackagesBuilderImpl;
import io.opentelemetry.javaagent.tooling.bootstrap.BootstrapPackagesConfigurer;
import io.opentelemetry.javaagent.tooling.config.EarlyInitAgentConfig;
import io.opentelemetry.javaagent.tooling.field.FieldBackedImplementationConfiguration;
import io.opentelemetry.javaagent.tooling.field.VirtualFieldImplementationInstaller;
import io.opentelemetry.javaagent.tooling.field.VirtualFieldImplementationInstallerFactory;
import io.opentelemetry.javaagent.tooling.ignore.IgnoreAllow;
import io.opentelemetry.javaagent.tooling.ignore.IgnoredClassLoadersMatcher;
import io.opentelemetry.javaagent.tooling.ignore.IgnoredTypesBuilderImpl;
import io.opentelemetry.javaagent.tooling.ignore.IgnoredTypesMatcher;
import io.opentelemetry.javaagent.tooling.internal.AgentCircularityLock;
import io.opentelemetry.javaagent.tooling.muzzle.AgentTooling;
import io.opentelemetry.javaagent.tooling.util.Trie;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.SdkAutoconfigureAccess;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfigurationProvider;
import io.opentelemetry.sdk.autoconfigure.internal.AutoConfigureUtil;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DeclarativeConfigurationMapper;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DeclarativeConfigurationYamlParser;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import javax.annotation.Nullable;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.agent.builder.AgentBuilderUtil;
import net.bytebuddy.description.type.TypeDefinition;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.dynamic.VisibilityBridgeStrategy;
import net.bytebuddy.dynamic.scaffold.InstrumentedType;
import net.bytebuddy.dynamic.scaffold.MethodGraph;
import net.bytebuddy.utility.JavaModule;

public class AgentInstaller {

  private static final Logger logger = Logger.getLogger(AgentInstaller.class.getName());

  private static final String STRICT_CONTEXT_STRESSOR_MILLIS =
      "otel.javaagent.testing.strict-context-stressor-millis";

  private static final Map<String, List<Runnable>> classLoadCallbacks = new HashMap<>();

  private static volatile boolean instrumentationInstalled;

  public static void installBytebuddyAgent(Instrumentation inst, ClassLoader extensionClassLoader) {
    addByteBuddyRawSetting();

    Integer strictContextStressorMillis = Integer.getInteger(STRICT_CONTEXT_STRESSOR_MILLIS);
    if (strictContextStressorMillis != null) {
      ContextStorage.addWrapper(
          storage -> new StrictContextStressor(storage, strictContextStressorMillis));
    }

    logVersionInfo();
    if (EarlyInitAgentConfig.get().isEnabled()) {
      List<AgentListener> agentListeners = loadOrdered(AgentListener.class, extensionClassLoader);
      installBytebuddyAgent(inst, extensionClassLoader, agentListeners);
    } else {
      logger.fine("Agent is disabled, not installing instrumentations.");
    }
  }

  private static void installBytebuddyAgent(
      Instrumentation inst,
      ClassLoader extensionClassLoader,
      Iterable<AgentListener> agentListeners) {

    WeakRefAsyncOperationEndStrategies.initialize();
    EmbeddedInstrumentationProperties.setPropertiesLoader(extensionClassLoader);
    setDefineClassHandler();
    FieldBackedImplementationConfiguration.configure();
    preloadClasses();

    AgentBuilder agentBuilder =
        newAgentBuilder(
                // default method graph compiler inspects the class hierarchy, we don't need it, so
                // we use a simpler and faster strategy instead
                new ByteBuddy()
                    .with(MethodGraph.Compiler.ForDeclaredMethods.INSTANCE)
                    .with(VisibilityBridgeStrategy.Default.NEVER)
                    .with(InstrumentedType.Factory.Default.FROZEN))
            .with(AgentBuilder.TypeStrategy.Default.DECORATE)
            .disableClassFormatChanges()
            .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new RedefinitionDiscoveryStrategy())
            .with(AgentBuilder.DescriptionStrategy.Default.POOL_ONLY)
            .with(AgentTooling.poolStrategy())
            .with(AgentTooling.transformListener())
            .with(AgentTooling.locationStrategy());

    if (JavaModule.isSupported()) {
      agentBuilder = agentBuilder.with(new ExposeAgentBootstrapListener(inst));
    }
    if (logger.isLoggable(FINE)) {
      agentBuilder =
          agentBuilder
              .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
              .with(new RedefinitionDiscoveryStrategy())
              .with(new RedefinitionLoggingListener())
              .with(new TransformLoggingListener());
    }

    installEarlyInstrumentation(agentBuilder, inst);
    if (System.getProperty("otel.config.file") != null
        || System.getenv("OTEL_CONFIG_FILE") != null) {
      initializeDeclarativeConfigProviders(extensionClassLoader);
    }

    AutoConfiguredOpenTelemetrySdk autoConfiguredSdk =
        installOpenTelemetrySdk(declarativeConfigComponentLoader(extensionClassLoader));
    ConfigProperties sdkConfig = getConfig(autoConfiguredSdk);

    setBootstrapPackages(sdkConfig, extensionClassLoader);
    ConfiguredResourceAttributesHolder.initialize(
        SdkAutoconfigureAccess.getResource(autoConfiguredSdk).getAttributes());

    for (BeforeAgentListener agentListener :
        loadOrdered(BeforeAgentListener.class, extensionClassLoader)) {
      agentListener.beforeAgent(autoConfiguredSdk);
    }

    agentBuilder = agentBuilder.with(new ClassLoadListener());
    agentBuilder = configureIgnoredTypes(sdkConfig, extensionClassLoader, agentBuilder);

    int numberOfLoadedExtensions = 0;
    for (AgentExtension agentExtension : loadOrdered(AgentExtension.class, extensionClassLoader)) {
      if (logger.isLoggable(FINE)) {
        logger.log(
            FINE,
            "Loading extension {0} [class {1}]",
            new Object[] {agentExtension.extensionName(), agentExtension.getClass().getName()});
      }
      try {
        agentBuilder = agentExtension.extend(agentBuilder, sdkConfig);
        numberOfLoadedExtensions++;
      } catch (Exception | LinkageError e) {
        logger.log(
            SEVERE,
            "Unable to load extension "
                + agentExtension.extensionName()
                + " [class "
                + agentExtension.getClass().getName()
                + "]",
            e);
      }
    }
    logger.log(FINE, "Installed {0} extension(s)", numberOfLoadedExtensions);

    // eagerly initialize context storage before any instrumentation is active, so that its lazy
    // initialization cannot happen while an instrumented method holds a class loader lock that
    // the initializing thread needs, see
    // https://github.com/open-telemetry/opentelemetry-java/issues/8434
    // note that this also finalizes the storage - ContextStorage.addWrapper() calls made after
    // this point are ignored
    ContextStorage.get();

    agentBuilder = AgentBuilderUtil.optimize(agentBuilder);
    ClassFileTransformer transformer = agentBuilder.installOn(inst);
    LambdaTransformer lambdaTransformer;
    if (JavaModule.isSupported()) {
      // wrapping in a JPMS compliant implementation
      lambdaTransformer = new Java9LambdaTransformer(transformer);
    } else {
      // wrapping in a java 8 compliant transformer
      lambdaTransformer = new Java8LambdaTransformer(transformer);
    }
    LambdaTransformerHolder.setLambdaTransformer(lambdaTransformer);

    instrumentationInstalled = true;

    addHttpServerResponseCustomizers(extensionClassLoader);
    addSqlCommenterCustomizers(extensionClassLoader);

    runAfterAgentListeners(agentListeners, autoConfiguredSdk);
  }

  private static ConfigProperties getConfig(AutoConfiguredOpenTelemetrySdk autoConfiguredSdk) {
    ConfigProperties config = AutoConfigureUtil.getConfig(autoConfiguredSdk);
    return config == null ? EmptyConfigProperties.INSTANCE : config;
  }

  private static void preloadClasses() {
    // preload ThreadLocalRandom to avoid occasional
    // java.lang.ClassCircularityError: java/util/concurrent/ThreadLocalRandom
    // see https://github.com/raphw/byte-buddy/issues/1666 and
    // https://bugs.openjdk.org/browse/JDK-8164165
    ThreadLocalRandom.current();

    // preload the anonymous class used by MethodHandle.customize() to avoid
    // java.lang.ClassCircularityError: java/lang/invoke/MethodHandle$1
    // on jdk 17, which breaks all further invokedynamic call site linking in the jvm.
    // MethodHandle.customize() only runs after a number of call sites have been linked, so linking
    // a single call site here would not reliably trigger the load.
    try {
      Class.forName("java.lang.invoke.MethodHandle$1", false, null);
    } catch (ClassNotFoundException ignored) {
      // this class does not exist on all jdk versions
    }
  }

  private static AgentBuilder newAgentBuilder(ByteBuddy byteBuddy) {
    // AgentBuilder.Default constructor triggers sun.misc.Unsafe::objectFieldOffset called warning
    // AgentBuilder$Default.<init>
    // -> NexusAccessor.<clinit>
    // -> ClassInjector$UsingReflection.<clinit>
    // -> ClassInjector$UsingUnsafe.<clinit>
    // -> WARNING: sun.misc.Unsafe::objectFieldOffset called by
    // net.bytebuddy.dynamic.loading.ClassInjector$UsingUnsafe$Dispatcher$CreationAction
    // we don't use byte-buddy nexus so we disable it and later restore the original value for the
    // system property
    String originalNexusDisabled = System.setProperty("net.bytebuddy.nexus.disabled", "true");
    try {
      return new AgentBuilder.Default(byteBuddy).with(AgentCircularityLock.INSTANCE);
    } finally {
      // restore the original value for the nexus disabled property
      if (originalNexusDisabled != null) {
        System.setProperty("net.bytebuddy.nexus.disabled", originalNexusDisabled);
      } else {
        System.clearProperty("net.bytebuddy.nexus.disabled");
      }
    }
  }

  private static void installEarlyInstrumentation(
      AgentBuilder agentBuilder, Instrumentation instrumentation) {
    // We are only going to install the virtual fields here. Installing virtual field changes class
    // structure and can not be applied to already loaded classes.
    agentBuilder = agentBuilder.with(AgentBuilder.RedefinitionStrategy.DISABLED);

    AgentBuilder.Identified.Extendable extendableAgentBuilder =
        agentBuilder
            // ignore classes that are not in boot loader, this also ignores classes in our agent
            // loader
            .ignore(any(), Objects::nonNull)
            // turn off after instrumentation is installed
            .or(target -> instrumentationInstalled)
            .type(none())
            .transform(
                (builder, typeDescription, classLoader, module, protectionDomain) -> builder);

    VirtualFieldImplementationInstallerFactory virtualFieldInstallerFactory =
        VirtualFieldImplementationInstallerFactory.getInstance();
    for (EarlyInstrumentationModule earlyInstrumentationModule :
        loadOrdered(EarlyInstrumentationModule.class, Utils.getExtensionsClassLoader())) {

      VirtualFieldImplementationInstaller contextProvider =
          virtualFieldInstallerFactory.create(
              earlyInstrumentationModule.getInstrumentationModule());
      extendableAgentBuilder = contextProvider.injectFields(extendableAgentBuilder);
    }

    agentBuilder = AgentBuilderUtil.optimize(extendableAgentBuilder);
    agentBuilder.installOn(instrumentation);
  }

  private static void initializeDeclarativeConfigProviders(ClassLoader extensionClassLoader) {
    try {
      Class<?> providerLoader =
          Class.forName(
              "io.opentelemetry.sdk.autoconfigure.declarativeconfig.internal.DeclarativeConfigProviderLoader",
              true,
              extensionClassLoader);
      Method resolveProvider =
          providerLoader.getDeclaredMethod(
              "resolveProvider",
              AtomicReference.class,
              Class.class,
              ComponentLoader.class,
              String.class);
      resolveProvider.setAccessible(true);
      ComponentLoader componentLoader = ComponentLoader.forClassLoader(extensionClassLoader);
      initializeDeclarativeConfigProvider(
          providerLoader,
          resolveProvider,
          "MAPPER",
          DeclarativeConfigurationMapper.class,
          componentLoader,
          "No DeclarativeConfigurationMapper provider is available. Add the optional opentelemetry-sdk-extension-declarative-config-jackson2 artifact or register a custom mapper provider.");
      initializeDeclarativeConfigProvider(
          providerLoader,
          resolveProvider,
          "YAML_PARSER",
          DeclarativeConfigurationYamlParser.class,
          componentLoader,
          "No DeclarativeConfigurationYamlParser provider is available. Add the optional opentelemetry-sdk-extension-declarative-config-snakeyaml-engine2 artifact or register a custom parser provider.");
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(
          "Unable to initialize declarative configuration providers", e);
    }
  }

  private static ComponentLoader declarativeConfigComponentLoader(
      ClassLoader extensionClassLoader) {
    ComponentLoader delegate = ComponentLoader.forClassLoader(extensionClassLoader);
    return new ComponentLoader() {
      @Override
      public <T> Iterable<T> load(Class<T> spiClass) {
        Iterable<T> providers = delegate.load(spiClass);
        if (spiClass != DeclarativeConfigurationProvider.class) {
          return providers;
        }
        return () -> {
          Iterator<T> iterator = providers.iterator();
          return new Iterator<T>() {
            @Override
            public boolean hasNext() {
              return iterator.hasNext();
            }

            @Override
            public T next() {
              // Initialize before constructing extension providers, which may parse configuration.
              initializeDeclarativeConfigProviders(extensionClassLoader);
              return iterator.next();
            }
          };
        };
      }
    };
  }

  private static void initializeDeclarativeConfigProvider(
      Class<?> providerLoader,
      Method resolveProvider,
      String cacheFieldName,
      Class<?> providerType,
      ComponentLoader componentLoader,
      String errorMessage)
      throws ReflectiveOperationException {
    Field cacheField = providerLoader.getDeclaredField(cacheFieldName);
    cacheField.setAccessible(true);
    AtomicReference<?> cache = (AtomicReference<?>) cacheField.get(null);
    try {
      resolveProvider.invoke(null, cache, providerType, componentLoader, errorMessage);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException) {
        throw (RuntimeException) cause;
      }
      if (cause instanceof Error) {
        throw (Error) cause;
      }
      throw new IllegalStateException(cause);
    }
  }

  private static void setBootstrapPackages(
      ConfigProperties config, ClassLoader extensionClassLoader) {
    BootstrapPackagesBuilderImpl builder = new BootstrapPackagesBuilderImpl();
    for (BootstrapPackagesConfigurer configurer :
        load(BootstrapPackagesConfigurer.class, extensionClassLoader)) {
      configurer.configure(builder, config);
    }
    BootstrapPackagePrefixesHolder.setBoostrapPackagePrefixes(builder.build());
  }

  private static void setDefineClassHandler() {
    DefineClassHelper.internalSetHandler(DefineClassHandler.INSTANCE);
  }

  private static AgentBuilder configureIgnoredTypes(
      ConfigProperties config, ClassLoader extensionClassLoader, AgentBuilder agentBuilder) {
    IgnoredTypesBuilderImpl builder = new IgnoredTypesBuilderImpl();
    for (IgnoredTypesConfigurer configurer :
        loadOrdered(IgnoredTypesConfigurer.class, extensionClassLoader)) {
      configurer.configure(builder, config);
    }

    Trie<Boolean> ignoredTasksTrie = builder.buildIgnoredTasksTrie();
    InstrumentedTaskClasses.setIgnoredTaskClassesPredicate(ignoredTasksTrie::contains);
    Trie<IgnoreAllow> ignoredClassLoadersTrie = builder.buildIgnoredClassLoadersTrie();
    DefineClassHandler.setIgnoredClassLoadersPredicate(classLoader -> {
      if (classLoader == null) {
        return false;
      }
      IgnoreAllow ignored = ignoredClassLoadersTrie.getOrNull(classLoader.getClass().getName());
      return ignored == IgnoreAllow.IGNORE;
    });

    return agentBuilder
        .ignore(any(), new IgnoredClassLoadersMatcher(ignoredClassLoadersTrie))
        .or(new IgnoredTypesMatcher(builder.buildIgnoredTypesTrie()))
        .or((typeDescription, classLoader, module, classBeingRedefined, protectionDomain) ->
            HelperInjector.isInjectedClass(classLoader, typeDescription.getName()));
  }

  private static void addHttpServerResponseCustomizers(ClassLoader extensionClassLoader) {
    List<HttpServerResponseCustomizer> customizers =
        load(HttpServerResponseCustomizer.class, extensionClassLoader);

    HttpServerResponseCustomizerHolder.setCustomizer(
        new HttpServerResponseCustomizer() {
          @Override
          public <T> void customize(
              Context serverContext, T response, HttpServerResponseMutator<T> responseMutator) {

            for (HttpServerResponseCustomizer modifier : customizers) {
              try {
                modifier.customize(serverContext, response, responseMutator);
              } catch (Throwable t) {
                logger.log(
                    FINE,
                    "Failed to customize HTTP server response with "
                        + modifier.getClass().getName(),
                    t);
              }
            }
          }
        });
  }

  private static void addSqlCommenterCustomizers(ClassLoader extensionClassLoader) {
    List<SqlCommenterCustomizer> customizers =
        load(SqlCommenterCustomizer.class, extensionClassLoader);

    SqlCommenterCustomizerHolder.setCustomizer(builder -> {
      for (SqlCommenterCustomizer modifier : customizers) {
        modifier.customize(builder);
      }
    });
  }

  private static void runAfterAgentListeners(
      Iterable<AgentListener> agentListeners, AutoConfiguredOpenTelemetrySdk autoConfiguredSdk) {
    // java.util.logging.LogManager maintains a final static LogManager, which is created during
    // class initialization. Some AgentListener implementations may use JRE bootstrap classes
    // which touch this class (e.g. JFR classes or some MBeans).
    // It is worth noting that starting from Java 9 (JEP 264) Java platform classes no longer use
    // JUL directly, but instead they use a new System.Logger interface, so the LogManager issue
    // applies mainly to Java 8.
    // This means applications which require a custom LogManager may not have a chance to set the
    // global LogManager if one of those AgentListeners runs first: it will incorrectly
    // set the global LogManager to the default JVM one in cases where the instrumented application
    // sets the LogManager system property or when the custom LogManager class is not on the system
    // classpath.
    // Our solution is to delay the initialization of AgentListeners when we detect a custom
    // log manager being used.
    // Once we see the LogManager class loading, it's safe to run AgentListener#afterAgent() because
    // the application is already setting the global LogManager and AgentListener won't be able
    // to touch it due to class loader locking.
    boolean javaBefore9 = isJavaBefore9();
    if (!AgentDistributionConfig.get().isForceSynchronousAgentListeners()
        && javaBefore9
        && isAppUsingCustomLogManager()) {
      logger.fine("Custom JUL LogManager detected: delaying AgentListener#afterAgent() calls");
      registerClassLoadCallback(
          "java.util.logging.LogManager",
          new DelayedAfterAgentCallback(agentListeners, autoConfiguredSdk));
    } else {
      if (javaBefore9) {
        // force LogManager to be initialized while we are single-threaded, because if we wait,
        // LogManager initialization can cause a deadlock in Java 8 if done by two different threads
        LogManager.getLogManager();
      }
      for (AgentListener agentListener : agentListeners) {
        agentListener.afterAgent(autoConfiguredSdk);
      }
    }
  }

  private static boolean isJavaBefore9() {
    return System.getProperty("java.version").startsWith("1.");
  }

  private static void addByteBuddyRawSetting() {
    String savedPropertyValue = System.getProperty(TypeDefinition.RAW_TYPES_PROPERTY);
    try {
      System.setProperty(TypeDefinition.RAW_TYPES_PROPERTY, "true");
      boolean rawTypes = TypeDescription.AbstractBase.RAW_TYPES;
      if (!rawTypes) {
        logger.log(FINE, "Too late to enable {0}", TypeDefinition.RAW_TYPES_PROPERTY);
      }
    } finally {
      if (savedPropertyValue == null) {
        System.clearProperty(TypeDefinition.RAW_TYPES_PROPERTY);
      } else {
        System.setProperty(TypeDefinition.RAW_TYPES_PROPERTY, savedPropertyValue);
      }
    }
  }

  static class RedefinitionLoggingListener implements AgentBuilder.RedefinitionStrategy.Listener {

    private static final Logger logger =
        Logger.getLogger(RedefinitionLoggingListener.class.getName());

    @Override
    public void onBatch(int index, List<Class<?>> batch, List<Class<?>> types) {}

    @Override
    public Iterable<? extends List<Class<?>>> onError(
        int index, List<Class<?>> batch, Throwable throwable, List<Class<?>> types) {
      if (logger.isLoggable(FINE)) {
        logger.log(
            FINE,
            "Exception while retransforming " + batch.size() + " classes: " + batch,
            throwable);
      }
      return emptyList();
    }

    @Override
    public void onComplete(
        int amount, List<Class<?>> types, Map<List<Class<?>>, Throwable> failures) {}
  }

  static class TransformLoggingListener extends AgentBuilder.Listener.Adapter {

    private static final TransformSafeLogger logger =
        TransformSafeLogger.getLogger(TransformLoggingListener.class);

    @Override
    public void onError(
        String typeName,
        ClassLoader classLoader,
        JavaModule module,
        boolean loaded,
        Throwable throwable) {

      if (logger.isLoggable(FINE)) {
        logger.log(
            FINE,
            "Failed to handle {0} for transformation on class loader {1}",
            new Object[] {typeName, classLoader},
            throwable);
      }
    }

    @Override
    public void onTransformation(
        TypeDescription typeDescription,
        ClassLoader classLoader,
        JavaModule module,
        boolean loaded,
        DynamicType dynamicType) {
      if (logger.isLoggable(FINE)) {
        logger.log(
            FINE, "Transformed {0} -- {1}", new Object[] {typeDescription.getName(), classLoader});
      }
    }
  }

  /**
   * Register a callback to run when a class is loading.
   *
   * <p>Caveats:
   *
   * <ul>
   *   <li>This callback will be invoked by a jvm class transformer.
   *   <li>Classes filtered out by {@link AgentInstaller}'s skip list will not be matched.
   * </ul>
   *
   * @param className name of the class to match against
   * @param callback runnable to invoke when class name matches
   */
  public static void registerClassLoadCallback(String className, Runnable callback) {
    synchronized (classLoadCallbacks) {
      List<Runnable> callbacks =
          classLoadCallbacks.computeIfAbsent(className, k -> new ArrayList<>());
      callbacks.add(callback);
    }
  }

  private static class DelayedAfterAgentCallback implements Runnable {

    private final Iterable<AgentListener> agentListeners;
    private final AutoConfiguredOpenTelemetrySdk autoConfiguredSdk;

    private DelayedAfterAgentCallback(
        Iterable<AgentListener> agentListeners, AutoConfiguredOpenTelemetrySdk autoConfiguredSdk) {
      this.agentListeners = agentListeners;
      this.autoConfiguredSdk = autoConfiguredSdk;
    }

    @Override
    public void run() {
      /*
       * This callback is called from within bytecode transformer. This can be a problem if callback tries
       * to load classes being transformed. To avoid this we start a thread here that calls the callback.
       * This seems to resolve this problem.
       */
      Thread thread = new Thread(this::runAgentListeners);
      thread.setName("delayed-agent-listeners");
      thread.setDaemon(true);
      thread.setContextClassLoader(null);
      thread.start();
    }

    private void runAgentListeners() {
      for (AgentListener agentListener : agentListeners) {
        try {
          agentListener.afterAgent(autoConfiguredSdk);
        } catch (RuntimeException e) {
          logger.log(SEVERE, "Failed to execute " + agentListener.getClass().getName(), e);
        }
      }
    }
  }

  private static class ClassLoadListener extends AgentBuilder.Listener.Adapter {
    @Override
    public void onComplete(
        String typeName, ClassLoader classLoader, JavaModule javaModule, boolean b) {
      List<Runnable> callbacks;
      synchronized (classLoadCallbacks) {
        List<Runnable> registeredCallbacks = classLoadCallbacks.get(typeName);
        if (registeredCallbacks == null) {
          return;
        }
        callbacks = new ArrayList<>(registeredCallbacks);
      }
      for (Runnable callback : callbacks) {
        callback.run();
      }
    }
  }

  // visible for testing
  static class RedefinitionDiscoveryStrategy
      implements AgentBuilder.RedefinitionStrategy.DiscoveryStrategy {
    private static final AgentBuilder.RedefinitionStrategy.DiscoveryStrategy delegate =
        AgentBuilder.RedefinitionStrategy.DiscoveryStrategy.Reiterating.INSTANCE;

    @Override
    public Iterable<Iterable<Class<?>>> resolve(Instrumentation instrumentation) {
      // filter out our agent classes and injected helper classes
      return () ->
          streamOf(delegate.resolve(instrumentation))
              .flatMap(RedefinitionDiscoveryStrategy::filterClasses)
              .iterator();
    }

    private static Stream<Iterable<Class<?>>> filterClasses(Iterable<Class<?>> classes) {
      List<Class<?>> classLoaders = new ArrayList<>();
      List<Class<?>> otherClasses = new ArrayList<>();
      for (Class<?> c : classes) {
        if (isIgnored(c)) {
          continue;
        }
        if (ClassLoader.class.isAssignableFrom(c)) {
          classLoaders.add(c);
        } else {
          otherClasses.add(c);
        }
      }
      // Initializing non-inline advice may load injected helpers during retransformation.
      // Instrument class loaders in an earlier batch so those helpers can be defined.
      return Stream.of(classLoaders, otherClasses);
    }

    private static <T> Stream<T> streamOf(Iterable<T> iterable) {
      return StreamSupport.stream(iterable.spliterator(), false);
    }

    private static boolean isIgnored(Class<?> c) {
      ClassLoader cl = c.getClassLoader();
      if (cl instanceof AgentClassLoader || cl instanceof ExtensionClassLoader) {
        return true;
      }
      // ignore generate byte buddy helper class
      if (c.getName().startsWith("java.lang.ClassLoader$ByteBuddyAccessor$")) {
        return true;
      }

      return HelperInjector.isInjectedClass(c);
    }
  }

  /** Detect if the instrumented application is using a custom JUL LogManager. */
  private static boolean isAppUsingCustomLogManager() {
    String jbossHome = System.getenv("JBOSS_HOME");
    if (jbossHome != null) {
      logger.log(FINE, "Found JBoss: {0}; assuming app is using custom LogManager", jbossHome);
      // JBoss/Wildfly is known to set a custom log manager after startup.
      // Originally we were checking for the presence of a jboss class,
      // but it seems some non-jboss applications have jboss classes on the classpath.
      // This would cause AgentListener#afterAgent() calls to be delayed indefinitely.
      // Checking for an environment variable required by jboss instead.
      return true;
    }

    String customLogManager = System.getProperty("java.util.logging.manager");
    if (customLogManager != null) {
      logger.log(
          FINE,
          "Detected custom LogManager configuration: java.util.logging.manager={0}",
          customLogManager);
      boolean onSysClasspath =
          ClassLoader.getSystemResource(getResourceName(customLogManager)) != null;
      if (logger.isLoggable(FINE)) {
        logger.log(
            FINE,
            "Class {0} is on system classpath: {1}delaying AgentInstaller#afterAgent()",
            new Object[] {customLogManager, onSysClasspath ? "not " : ""});
      }
      // Some applications set java.util.logging.manager but never actually initialize the logger.
      // Check to see if the configured manager is on the system classpath.
      // If so, it should be safe to initialize AgentInstaller which will setup the log manager:
      // LogManager tries to load the implementation first using system CL, then falls back to
      // current context CL
      return !onSysClasspath;
    }

    return false;
  }

  private static void logVersionInfo() {
    VersionLogger.logAllVersions();
    if (logger.isLoggable(FINE)) {
      logger.log(
          FINE,
          "{0} loaded on {1}",
          new Object[] {AgentInstaller.class.getName(), AgentInstaller.class.getClassLoader()});
    }
  }

  private AgentInstaller() {}

  private static class StrictContextStressor implements ContextStorage, AutoCloseable {

    private final ContextStorage contextStorage;
    private final int sleepMillis;

    private StrictContextStressor(ContextStorage contextStorage, int sleepMillis) {
      this.contextStorage = contextStorage;
      this.sleepMillis = sleepMillis;
    }

    @Override
    public Scope attach(Context toAttach) {
      return wrap(contextStorage.attach(toAttach));
    }

    @Nullable
    @Override
    public Context current() {
      return contextStorage.current();
    }

    @Override
    public void close() throws Exception {
      if (contextStorage instanceof AutoCloseable) {
        ((AutoCloseable) contextStorage).close();
      }
    }

    private Scope wrap(Scope scope) {
      return () -> {
        try {
          Thread.sleep(sleepMillis);
        } catch (InterruptedException ignored) {
          Thread.currentThread().interrupt();
        }
        scope.close();
      };
    }
  }
}
