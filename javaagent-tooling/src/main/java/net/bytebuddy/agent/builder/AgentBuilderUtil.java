/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package net.bytebuddy.agent.builder;

import static java.util.Collections.emptyIterator;
import static java.util.Collections.singleton;
import static java.util.logging.Level.FINE;

import io.opentelemetry.javaagent.bootstrap.AgentClassLoader;
import io.opentelemetry.javaagent.extension.matcher.internal.DelegatingMatcher;
import io.opentelemetry.javaagent.extension.matcher.internal.DelegatingSuperTypeMatcher;
import io.opentelemetry.javaagent.tooling.DefineClassHandler;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.bytebuddy.agent.builder.AgentBuilder.Default.Transformation;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.BooleanMatcher;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ErasureMatcher;
import net.bytebuddy.matcher.HasSuperClassMatcher;
import net.bytebuddy.matcher.HasSuperTypeMatcher;
import net.bytebuddy.matcher.NameMatcher;
import net.bytebuddy.matcher.StringMatcher;
import net.bytebuddy.matcher.StringSetMatcher;
import net.bytebuddy.utility.JavaModule;

/** This class is in byte buddy package to get access to package private members and types. */
public class AgentBuilderUtil {
  private static final Logger logger = Logger.getLogger(AgentBuilderUtil.class.getName());

  private static final Field agentBuilderTransformationsField =
      getField(AgentBuilder.Default.class, "transformations", true);
  private static final Field rawConjunctionMatchersField =
      getField(AgentBuilder.RawMatcher.Conjunction.class, "matchers");
  private static final Field forElementMatcherField =
      getField(AgentBuilder.RawMatcher.ForElementMatchers.class, "typeMatcher");
  private static final Field nameMatcherField = getField(NameMatcher.class, "matcher");
  private static final Field hasSuperClassMatcherField =
      getField(HasSuperClassMatcher.class, "matcher");
  private static final Field hasSuperTypeMatcherField =
      getField(HasSuperTypeMatcher.class, "matcher");
  private static final Field erasureMatcherField = getField(ErasureMatcher.class, "matcher");
  private static final Field conjunctionMatchersField =
      getField(ElementMatcher.Junction.Conjunction.class, "matchers");
  private static final Field disjunctionMatchersField =
      getField(ElementMatcher.Junction.Disjunction.class, "matchers");
  private static final Field stringMatcherValueField = getField(StringMatcher.class, "value");
  private static final Field stringMatcherModeField = getField(StringMatcher.class, "mode");
  private static final Field stringSetMatcherValuesField =
      getField(StringSetMatcher.class, "values");

  private static final ClassValue<Set<String>> loadedTypeNames =
      new ClassValue<Set<String>>() {
        @Override
        protected Set<String> computeValue(Class<?> type) {
          Set<String> names = new HashSet<>();
          names.add(type.getName());
          Class<?> superClass = type.getSuperclass();
          if (superClass != null) {
            names.addAll(loadedTypeNames.get(superClass));
          }
          for (Class<?> interfaceType : type.getInterfaces()) {
            names.addAll(loadedTypeNames.get(interfaceType));
          }
          return names;
        }
      };

  private AgentBuilderUtil() {}

  /**
   * Replaces byte buddy transformer list with a proxy that does not return the transformers that we
   * know are not going to match for currently transformed class. Also prefilters matchers for
   * loaded classes using their names and hierarchies.
   */
  public static AgentBuilder optimize(AgentBuilder agentBuilder) {
    try {
      agentBuilder = agentBuilder.with(new TransformContext());

      optimize((AgentBuilder.Default) agentBuilder);
    } catch (Exception e) {
      throw new IllegalStateException("Failed to optimize transformations", e);
    }
    return agentBuilder;
  }

  private static void optimize(AgentBuilder.Default agentBuilder) throws Exception {
    // class names that have a matcher that matches by name
    Set<String> classNames = new HashSet<>();
    // class names that have a matcher that matches subtypes
    Set<String> superTypeNames = new HashSet<>();
    List<Transformation> unoptimizedTransformations = new ArrayList<>();
    List<Transformation> transformations = new ArrayList<>();
    for (Transformation transformation : agentBuilder.transformations) {
      AgentBuilder.RawMatcher matcher = transformation.getMatcher();
      // attempt to decompose the matcher and find if it applies to a named class or a subclass
      Result result = inspect(matcher);
      if (result == null) {
        // we were not able to decompose the matcher
        unoptimizedTransformations.add(transformation);
      } else if (result.subtype) {
        superTypeNames.addAll(result.names);
      } else {
        classNames.addAll(result.names);
      }
      if (result != null) {
        transformation =
            new Transformation(
                new LoadedTypeMatcher(matcher, result),
                transformation.getTransformers(),
                transformation.isTerminal());
      }
      transformations.add(transformation);
    }

    List<?> list =
        (List<?>)
            Proxy.newProxyInstance(
                AgentBuilderUtil.class.getClassLoader(),
                new Class<?>[] {List.class},
                (proxy, method, args) -> {
                  String name = TransformContext.getTransformedClassName();
                  // iterator() is the only method we expect to be called on this List
                  if (name != null && "iterator".equals(method.getName())) {
                    // we know that this class is going to be transformed
                    if (classNames.contains(name) || superTypeNames.contains(name)) {
                      return transformations.iterator();
                    }
                    // we already know that loading this class is going to fail, no need to
                    // transform it
                    if (DefineClassHandler.isFailedClass(name)) {
                      return emptyIterator();
                    }
                    Set<String> loadingSuperTypes = DefineClassHandler.getSuperTypes();
                    // super types set should contain at least java.lang.Object if this set is
                    // empty something unexpected has happened, run all transformations
                    if (loadingSuperTypes.isEmpty()) {
                      return transformations.iterator();
                    }
                    // A class usually has fewer supertypes than the combined targets of all
                    // matchers, so iterate the class's supertypes and search the matcher targets.
                    for (String className : loadingSuperTypes) {
                      if (superTypeNames.contains(className)) {
                        // we know that this class is going to be transformed
                        return transformations.iterator();
                      }
                    }

                    // apply only the transformations that we can't decompose
                    return unoptimizedTransformations.iterator();
                  }

                  return method.invoke(transformations, args);
                });

    agentBuilderTransformationsField.set(agentBuilder, list);
  }

  @Nullable
  private static Result inspect(AgentBuilder.RawMatcher matcher) throws Exception {
    if (matcher instanceof AgentBuilder.RawMatcher.Conjunction) {
      List<AgentBuilder.RawMatcher> matchers = getDelegateMatchers(matcher);
      if (!matchers.isEmpty()) {
        // with our current matchers we only need to inspect the first element of the conjunction
        return inspect(matchers.get(0));
      }
    } else if (matcher instanceof AgentBuilder.RawMatcher.ForElementMatchers) {
      ElementMatcher<?> elementMatcher =
          getDelegateMatcher((AgentBuilder.RawMatcher.ForElementMatchers) matcher);
      Result result = inspect(elementMatcher);
      if (result == null && logger.isLoggable(FINE) && shouldLog(elementMatcher)) {
        logger.log(FINE, "Could not decompose matcher {0}", elementMatcher);
      }
      return result;
    }

    return null;
  }

  @Nullable
  private static Result inspect(ElementMatcher<?> matcher) throws Exception {
    if (matcher instanceof DelegatingMatcher) {
      Result result = inspect(((DelegatingMatcher) matcher).getDelegate());
      if (matcher instanceof DelegatingSuperTypeMatcher) {
        return Result.subtype(result);
      }
      return result;
    } else if (matcher instanceof HasSuperClassMatcher) {
      return Result.subtype(inspect(getDelegateMatcher((HasSuperClassMatcher<?>) matcher)));
    } else if (matcher instanceof HasSuperTypeMatcher) {
      return Result.subtype(inspect(getDelegateMatcher((HasSuperTypeMatcher<?>) matcher)));
    } else if (matcher instanceof ErasureMatcher) {
      return inspect(getDelegateMatcher((ErasureMatcher<?>) matcher));
    } else if (matcher instanceof NameMatcher) {
      return inspectNameMatcher((NameMatcher<?>) matcher);
    } else if (matcher instanceof ElementMatcher.Junction.Conjunction) {
      List<ElementMatcher<?>> matchers =
          getDelegateMatchers((ElementMatcher.Junction.Conjunction<?>) matcher);
      for (ElementMatcher<?> elementMatcher : matchers) {
        // For conjunction to match all elements need to match, we can return result for any element
        // here since we are using it as a negative match - if it does not match the whole matcher
        // can't match.
        Result result = inspect(elementMatcher);
        if (result != null) {
          return result;
        }
      }
    } else if (matcher instanceof ElementMatcher.Junction.Disjunction) {
      List<ElementMatcher<?>> matchers =
          getDelegateMatchers((ElementMatcher.Junction.Disjunction<?>) matcher);
      boolean subtype = false;
      Set<String> names = new HashSet<>();
      boolean failed = false;
      for (ElementMatcher<?> elementMatcher : matchers) {
        // For disjunction to match at least one element needs to match, we need to inspect all
        // elements and combine results to be able to tell whether the whole matcher could match.
        Result result = inspect(elementMatcher);
        if (result == null) {
          failed = true;
          break;
        }
        // Subtype matcher covers named matcher, if we have at least one subtype matcher we can
        // treat all named matchers as subtype matchers, if we have only named matchers we can treat
        // them as named matchers.
        subtype |= result.subtype;
        names.addAll(result.names);
      }
      if (!failed) {
        return subtype ? Result.subtype(names) : Result.named(names);
      }
    }

    return null;
  }

  @Nullable
  private static Result inspectNameMatcher(NameMatcher<?> nameMatcher) throws Exception {
    ElementMatcher<?> matcher = getDelegateMatcher(nameMatcher);
    if (matcher instanceof StringMatcher) {
      String value = getStringMatcherValue((StringMatcher) matcher);
      return Result.named(value);
    } else if (matcher instanceof StringSetMatcher) {
      Set<String> value = getStringSetMatcherValue((StringSetMatcher) matcher);
      return Result.named(value);
    }

    return null;
  }

  private static class Result {
    final Set<String> names = new HashSet<>();
    // true if matcher matches based on type hierarchy
    // false if matcher matches based on type name
    final boolean subtype;

    private Result(boolean subtype) {
      this.subtype = subtype;
    }

    @Nullable
    static Result subtype(@Nullable Result value) {
      if (value == null) {
        return null;
      }
      return subtype(value.names);
    }

    @Nullable
    static Result subtype(@Nullable Set<String> value) {
      return result(true, value);
    }

    @Nullable
    static Result named(@Nullable String value) {
      if (value == null) {
        return null;
      }
      return named(singleton(value));
    }

    @Nullable
    static Result named(@Nullable Set<String> value) {
      return result(false, value);
    }

    @Nullable
    private static Result result(boolean subtype, @Nullable Set<String> value) {
      if (value == null || value.isEmpty()) {
        return null;
      }
      Result result = new Result(subtype);
      result.names.addAll(value);
      return result;
    }

    @Override
    public String toString() {
      return (subtype ? "subtype of " : "named ") + names;
    }
  }

  private static ElementMatcher<?> getDelegateMatcher(
      AgentBuilder.RawMatcher.ForElementMatchers matcher) throws Exception {
    return (ElementMatcher<?>) forElementMatcherField.get(matcher);
  }

  private static ElementMatcher<?> getDelegateMatcher(NameMatcher<?> matcher) throws Exception {
    return (ElementMatcher<?>) nameMatcherField.get(matcher);
  }

  private static ElementMatcher<?> getDelegateMatcher(HasSuperClassMatcher<?> matcher)
      throws Exception {
    return (ElementMatcher<?>) hasSuperClassMatcherField.get(matcher);
  }

  private static ElementMatcher<?> getDelegateMatcher(HasSuperTypeMatcher<?> matcher)
      throws Exception {
    return (ElementMatcher<?>) hasSuperTypeMatcherField.get(matcher);
  }

  private static ElementMatcher<?> getDelegateMatcher(ErasureMatcher<?> matcher) throws Exception {
    return (ElementMatcher<?>) erasureMatcherField.get(matcher);
  }

  @SuppressWarnings("unchecked") // casting reflection result
  private static List<AgentBuilder.RawMatcher> getDelegateMatchers(AgentBuilder.RawMatcher matcher)
      throws Exception {
    return (List<AgentBuilder.RawMatcher>) rawConjunctionMatchersField.get(matcher);
  }

  @SuppressWarnings("unchecked") // casting reflection result
  private static List<ElementMatcher<?>> getDelegateMatchers(
      ElementMatcher.Junction.Conjunction<?> matcher) throws Exception {
    return (List<ElementMatcher<?>>) conjunctionMatchersField.get(matcher);
  }

  @SuppressWarnings("unchecked") // casting reflection result
  private static List<ElementMatcher<?>> getDelegateMatchers(
      ElementMatcher.Junction.Disjunction<?> matcher) throws Exception {
    return (List<ElementMatcher<?>>) disjunctionMatchersField.get(matcher);
  }

  /**
   * @return the value given string matcher matches when matcher mode is
   *     StringMatcher.Mode.EQUALS_FULLY, null otherwise
   */
  @Nullable
  private static String getStringMatcherValue(StringMatcher matcher) throws Exception {
    String value = (String) stringMatcherValueField.get(matcher);
    StringMatcher.Mode mode = (StringMatcher.Mode) stringMatcherModeField.get(matcher);
    return mode == StringMatcher.Mode.EQUALS_FULLY ? value : null;
  }

  @SuppressWarnings("unchecked") // casting reflection result
  private static Set<String> getStringSetMatcherValue(StringSetMatcher matcher) throws Exception {
    return (Set<String>) stringSetMatcherValuesField.get(matcher);
  }

  private static Field getField(Class<?> clazz, String name) {
    return getField(clazz, name, false);
  }

  private static Field getField(Class<?> clazz, String name, boolean canSet) {
    try {
      Field field = clazz.getDeclaredField(name);
      field.setAccessible(true);
      // JDK 26 prints a warning when the value of final field is changed with reflection. We avoid
      // this by transforming the class and stripping the final modifier. Here we check that the
      // final modifier was removed and fail fast if it is not, unless running unit tests.
      if (canSet
          && Modifier.isFinal(field.getModifiers())
          && AgentBuilderUtil.class.getClassLoader().getClass() == AgentClassLoader.class) {
        throw new IllegalStateException("Field " + clazz.getName() + "." + name + " is final");
      }
      return field;
    } catch (NoSuchFieldException e) {
      throw new IllegalStateException(e);
    }
  }

  private static boolean shouldLog(ElementMatcher<?> elementMatcher) {
    return !(elementMatcher instanceof BooleanMatcher);
  }

  // During agent installation, Byte Buddy checks already-loaded classes before
  // onDiscovery() records their names for the transformation-list proxy.
  // This matcher can reject those classes directly using their loaded hierarchy.
  private static class LoadedTypeMatcher implements AgentBuilder.RawMatcher {
    private final AgentBuilder.RawMatcher delegate;
    private final Result result;

    LoadedTypeMatcher(AgentBuilder.RawMatcher delegate, Result result) {
      this.delegate = delegate;
      this.result = result;
    }

    @Override
    public boolean matches(
        TypeDescription typeDescription,
        @Nullable ClassLoader classLoader,
        @Nullable JavaModule module,
        @Nullable Class<?> classBeingRedefined,
        @Nullable ProtectionDomain protectionDomain) {

      if (classBeingRedefined != null
          && cannotMatchLoadedType(result, typeDescription, classBeingRedefined)) {
        return false;
      }
      return delegate.matches(
          typeDescription, classLoader, module, classBeingRedefined, protectionDomain);
    }

    private static boolean cannotMatchLoadedType(
        Result result, TypeDescription typeDescription, Class<?> loadedClass) {
      if (result.names.contains(typeDescription.getName())) {
        return false;
      }
      if (!result.subtype) {
        return true;
      }
      Set<String> hierarchy = loadedTypeNames.get(loadedClass);
      // One matcher usually targets fewer names than a class hierarchy contains,
      // so iterate the matcher targets and search the class hierarchy.
      for (String name : result.names) {
        if (hierarchy.contains(name)) {
          return false;
        }
      }
      return true;
    }
  }

  private static class TransformContext extends AgentBuilder.Listener.Adapter {
    private static final ThreadLocal<String> currentTransformedName = new ThreadLocal<>();

    @Nullable
    static String getTransformedClassName() {
      return currentTransformedName.get();
    }

    @Override
    public void onDiscovery(
        String typeName,
        @Nullable ClassLoader classLoader,
        @Nullable JavaModule module,
        boolean loaded) {
      if (classLoader != null) {
        currentTransformedName.set(typeName);
      }
    }

    @Override
    public void onError(
        String typeName,
        @Nullable ClassLoader classLoader,
        @Nullable JavaModule module,
        boolean loaded,
        Throwable throwable) {
      currentTransformedName.remove();
    }

    @Override
    public void onComplete(
        String typeName,
        @Nullable ClassLoader classLoader,
        @Nullable JavaModule module,
        boolean loaded) {
      currentTransformedName.remove();
    }
  }
}
