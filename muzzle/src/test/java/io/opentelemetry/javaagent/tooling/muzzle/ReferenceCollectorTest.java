/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.muzzle;

import static io.opentelemetry.javaagent.tooling.muzzle.references.Flag.MinimumVisibilityFlag.PACKAGE_OR_HIGHER;
import static io.opentelemetry.javaagent.tooling.muzzle.references.Flag.MinimumVisibilityFlag.PROTECTED_OR_HIGHER;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.V1_8;

import external.instrumentation.ExternalHelper;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.OtherTestHelperClasses;
import io.opentelemetry.instrumentation.TestHelperClasses;
import io.opentelemetry.javaagent.tooling.ByteArrayUrl;
import io.opentelemetry.javaagent.tooling.muzzle.VirtualFieldMappings.Mapping;
import io.opentelemetry.javaagent.tooling.muzzle.VirtualFieldTestClasses.State;
import io.opentelemetry.javaagent.tooling.muzzle.references.ClassRef;
import io.opentelemetry.javaagent.tooling.muzzle.references.FieldRef;
import io.opentelemetry.javaagent.tooling.muzzle.references.Flag;
import io.opentelemetry.javaagent.tooling.muzzle.references.Flag.ManifestationFlag;
import io.opentelemetry.javaagent.tooling.muzzle.references.Flag.OwnershipFlag;
import io.opentelemetry.javaagent.tooling.muzzle.references.Flag.VisibilityFlag;
import io.opentelemetry.javaagent.tooling.muzzle.references.MethodRef;
import io.opentelemetry.javaagent.tooling.muzzle.references.Source;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import muzzle.TestClasses;
import muzzle.TestClasses.HelperAdvice;
import muzzle.TestClasses.LdcAdvice;
import muzzle.TestClasses.MethodBodyAdvice;
import muzzle.TestClasses.Nested;
import muzzle.other.OtherTestClasses;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;

class ReferenceCollectorTest {

  @Test
  void referenceCollectionsAreUnmodifiable() {
    Source[] sources = {new Source("Advice", 1)};
    Flag[] flags = {VisibilityFlag.PUBLIC};
    ClassRef reference =
        ClassRef.builder("Example")
            .addSource("Advice", 1)
            .addFlag(ManifestationFlag.NON_INTERFACE)
            .addInterfaceName("ExampleInterface")
            .addField(sources, flags, "value", Type.getType(String.class), true)
            .addMethod(sources, flags, "run", Type.VOID_TYPE)
            .build();

    assertReferenceCollectionsUnmodifiable(reference);
    assertReferenceCollectionsUnmodifiable(
        reference.merge(ClassRef.builder("Example").addSource("OtherAdvice", 2).build()));
  }

  private static void assertReferenceCollectionsUnmodifiable(ClassRef reference) {
    assertUnmodifiable(reference.getSources());
    assertUnmodifiable(reference.getFlags());
    assertUnmodifiable(reference.getInterfaceNames());
    assertUnmodifiable(reference.getFields());
    assertUnmodifiable(reference.getMethods());
    FieldRef field = reference.getFields().iterator().next();
    assertUnmodifiable(field.getSources());
    assertUnmodifiable(field.getFlags());
    MethodRef method = reference.getMethods().iterator().next();
    assertUnmodifiable(method.getSources());
    assertUnmodifiable(method.getFlags());
  }

  private static void assertUnmodifiable(Collection<?> collection) {
    assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(collection::clear);
  }

  @Test
  public void methodBodyCreatesReferences() {
    ReferenceCollector collector = new ReferenceCollector((String s) -> false);

    collector.collectReferencesFromAdvice(MethodBodyAdvice.class.getName());
    collector.prune();
    Map<String, ClassRef> references = collector.getReferences();

    assertThat(references)
        .containsOnlyKeys(
            Nested.A.class.getName(),
            Nested.B.class.getName(),
            Nested.SomeInterface.class.getName(),
            Nested.SomeImplementation.class.getName());

    ClassRef refB = references.get(Nested.B.class.getName());
    ClassRef refA = references.get(Nested.A.class.getName());

    // interface flags
    assertThat(refB.getFlags()).contains(ManifestationFlag.NON_INTERFACE);
    assertThat(references.get(Nested.SomeInterface.class.getName()).getFlags())
        .contains(ManifestationFlag.INTERFACE);

    // class access flags
    assertThat(refA.getFlags()).contains(PACKAGE_OR_HIGHER);
    assertThat(refB.getFlags()).contains(PACKAGE_OR_HIGHER);

    // method refs
    assertMethod(
        refB,
        "method",
        "(Ljava/lang/String;)Ljava/lang/String;",
        PACKAGE_OR_HIGHER,
        OwnershipFlag.NON_STATIC);
    assertMethod(refB, "methodWithPrimitives", "(Z)V", PACKAGE_OR_HIGHER, OwnershipFlag.NON_STATIC);
    assertMethod(refB, "staticMethod", "()V", PACKAGE_OR_HIGHER, OwnershipFlag.STATIC);
    assertMethod(
        refB,
        "methodWithArrays",
        "([Ljava/lang/String;)[Ljava/lang/Object;",
        PACKAGE_OR_HIGHER,
        OwnershipFlag.NON_STATIC);

    // field refs
    assertThat(refB.getFields()).isEmpty();
    assertThat(refA.getFields()).hasSize(2);
    assertField(refA, "publicB", PACKAGE_OR_HIGHER, OwnershipFlag.NON_STATIC);
    assertField(refA, "staticB", PACKAGE_OR_HIGHER, OwnershipFlag.STATIC);
  }

  @Test
  public void protectedRefTest() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(OtherTestClasses.Nested.B2.class.getName());
    collector.prune();
    Map<String, ClassRef> references = collector.getReferences();

    assertMethod(
        references.get(Nested.B.class.getName()),
        "protectedMethod",
        "()V",
        PROTECTED_OR_HIGHER,
        OwnershipFlag.NON_STATIC);
  }

  @Test
  public void ldcCreatesReferences() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(LdcAdvice.class.getName());
    collector.prune();
    Map<String, ClassRef> references = collector.getReferences();

    assertThat(references).containsKey(Nested.A.class.getName());
  }

  @Test
  public void instanceofCreatesReferences() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(TestClasses.InstanceofAdvice.class.getName());
    collector.prune();
    Map<String, ClassRef> references = collector.getReferences();

    assertThat(references).containsKey(Nested.A.class.getName());
  }

  @Test
  public void invokedynamicCreatesReferences() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(TestClasses.InvokeDynamicAdvice.class.getName());
    collector.prune();
    Map<String, ClassRef> references = collector.getReferences();

    assertThat(references).containsKey("muzzle.TestClasses$Nested$SomeImplementation");
    assertMethod(
        references.get("muzzle.TestClasses$Nested$SomeImplementation"),
        "someMethod",
        "()V",
        PACKAGE_OR_HIGHER,
        OwnershipFlag.NON_STATIC);
    assertThat(references).containsKey("muzzle.TestClasses$Nested$B");
    assertMethod(
        references.get("muzzle.TestClasses$Nested$B"),
        "staticMethod",
        "()V",
        PACKAGE_OR_HIGHER,
        OwnershipFlag.STATIC);
    assertThat(references).containsKey("muzzle.TestClasses$Nested$A");
    assertMethod(
        references.get("muzzle.TestClasses$Nested$A"),
        "<init>",
        "()V",
        PACKAGE_OR_HIGHER,
        OwnershipFlag.NON_STATIC);
  }

  @Test
  public void shouldCreateReferencesForHelperClasses() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(HelperAdvice.class.getName());
    Map<String, ClassRef> references = collector.getReferences();

    assertThat(references)
        .containsOnlyKeys(
            TestHelperClasses.Helper.class.getName(),
            TestHelperClasses.HelperSuperClass.class.getName(),
            TestHelperClasses.HelperInterface.class.getName());

    ClassRef helperSuperClass = references.get(TestHelperClasses.HelperSuperClass.class.getName());
    assertThat(helperSuperClass.getFlags()).contains(ManifestationFlag.ABSTRACT);
    assertHelperSuperClassMethod(helperSuperClass, true);
    assertMethod(
        helperSuperClass,
        "finalMethod",
        "()Ljava/lang/String;",
        VisibilityFlag.PUBLIC,
        OwnershipFlag.NON_STATIC,
        ManifestationFlag.FINAL);

    ClassRef helperInterface = references.get(TestHelperClasses.HelperInterface.class.getName());
    assertThat(helperInterface.getFlags()).contains(ManifestationFlag.ABSTRACT);
    assertHelperInterfaceMethod(helperInterface, true);

    ClassRef helperClass = references.get(TestHelperClasses.Helper.class.getName());
    assertThat(helperClass.getFlags()).contains(ManifestationFlag.NON_FINAL);
    assertHelperSuperClassMethod(helperClass, false);
    assertHelperInterfaceMethod(helperClass, false);
  }

  @Test
  public void shouldCollectFieldDeclarationReferences() {
    ReferenceCollector collector =
        new ReferenceCollector(s -> s.equals(DeclaredFieldTestClass.Helper.class.getName()));
    collector.collectReferencesFromAdvice(DeclaredFieldTestClass.Advice.class.getName());
    collector.prune();
    Map<String, ClassRef> references = collector.getReferences();

    ClassRef helperClass = references.get(DeclaredFieldTestClass.Helper.class.getName());
    FieldRef superField = findField(helperClass, "superField");
    assertThat(superField).isNotNull();
    assertThat(superField.isDeclared()).isFalse();

    FieldRef field = findField(helperClass, "helperField");
    assertThat(field).isNotNull();
    assertThat(field.isDeclared()).isTrue();

    ClassRef libraryBaseClass =
        references.get(DeclaredFieldTestClass.LibraryBaseClass.class.getName());
    assertThat(libraryBaseClass.getFields()).isEmpty();
  }

  @Test
  public void shouldFindAllHelperClasses() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(HelperAdvice.class.getName());
    collector.prune();
    List<String> helperClasses = collector.getSortedHelperClasses();

    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                TestHelperClasses.HelperInterface.class.getName(),
                TestHelperClasses.Helper.class.getName()));
    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                TestHelperClasses.HelperSuperClass.class.getName(),
                TestHelperClasses.Helper.class.getName()));
  }

  @Test
  public void shouldCorrectlyFindHelperClassesFromMultipleAdviceClasses() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(HelperAdvice.class.getName());
    collector.collectReferencesFromAdvice(TestClasses.HelperOtherAdvice.class.getName());
    collector.prune();
    List<String> helperClasses = collector.getSortedHelperClasses();

    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                TestHelperClasses.HelperInterface.class.getName(),
                TestHelperClasses.Helper.class.getName()));
    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                TestHelperClasses.HelperSuperClass.class.getName(),
                TestHelperClasses.Helper.class.getName()));
    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                OtherTestHelperClasses.TestEnum.class.getName(),
                OtherTestHelperClasses.TestEnum.class.getName() + "$1"));

    assertThat(helperClasses)
        .containsExactlyInAnyOrder(
            TestHelperClasses.HelperSuperClass.class.getName(),
            TestHelperClasses.HelperInterface.class.getName(),
            TestHelperClasses.Helper.class.getName(),
            OtherTestHelperClasses.Bar.class.getName(),
            OtherTestHelperClasses.Foo.class.getName(),
            OtherTestHelperClasses.TestEnum.class.getName(),
            OtherTestHelperClasses.TestEnum.class.getName() + "$1",
            OtherTestHelperClasses.class.getName() + "$1");
  }

  @Test
  public void shouldCorrectlyFindExternalInstrumentationClasses() {
    ReferenceCollector collector =
        new ReferenceCollector(s -> s.startsWith("external.instrumentation"));
    collector.collectReferencesFromAdvice(
        TestClasses.ExternalInstrumentationAdvice.class.getName());
    collector.prune();

    Map<String, ClassRef> references = collector.getReferences();
    assertThat(references.get("external.NotInstrumentation")).isNotNull();

    List<String> helperClasses = collector.getSortedHelperClasses();
    assertThat(helperClasses).containsExactly(ExternalHelper.class.getName());
  }

  @ParameterizedTest
  @MethodSource
  public void shouldCollectHelperClassesFromResourceFile(
      @SuppressWarnings("unused") String desc, String resource) {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromResource(HelperResource.create(resource, resource, false));
    collector.prune();

    List<String> helperClasses = collector.getSortedHelperClasses();
    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                TestHelperClasses.HelperInterface.class.getName(),
                TestHelperClasses.Helper.class.getName()));
    assertThat(helperClasses)
        .containsSubsequence(
            asList(
                TestHelperClasses.HelperSuperClass.class.getName(),
                TestHelperClasses.Helper.class.getName()));
  }

  @SuppressWarnings("unused")
  private static List<Arguments> shouldCollectHelperClassesFromResourceFile() {
    return unmodifiableList(
        asList(
            Arguments.of("Java SPI", "META-INF/services/test.resource.file"),
            Arguments.of(
                "AWS SDK v2 global interceptors file",
                "software/amazon/awssdk/global/handlers/execution.interceptors"),
            Arguments.of(
                "AWS SDK v2 service interceptors file",
                "software/amazon/awssdk/services/testservice/execution.interceptors"),
            Arguments.of(
                "AWS SDK v2 service (second level) interceptors file",
                "software/amazon/awssdk/services/testservice/testsubservice/execution.interceptors"),
            Arguments.of(
                "AWS SDK v1 global interceptors file",
                "com/amazonaws/global/handlers/request.handler2s"),
            Arguments.of(
                "AWS SDK v1 service interceptors file",
                "com/amazonaws/services/testservice/request.handler2s"),
            Arguments.of(
                "AWS SDK v1 service (second level) interceptors file",
                "com/amazonaws/services/testservice/testsubservice/request.handler2s")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "example.Provider",
        "example.Provider$Nested",
        "example.Prøvider",
      })
  void shouldCollectHelperClassesFromValidProviderNames(String provider) {
    RecordingClassLoader loader =
        new RecordingClassLoader("agent/providers", "\n" + provider + "\n\n");
    String internalName = provider.replace('.', '/');
    ClassWriter writer = new ClassWriter(0);
    writer.visit(V1_8, ACC_PUBLIC, internalName, null, "java/lang/Object", null);
    writer.visitEnd();
    loader.resources.put(
        internalName + ".class",
        ByteArrayUrl.create(internalName + ".class", writer.toByteArray()));
    ReferenceCollector collector = new ReferenceCollector(provider::equals, loader);

    collector.collectReferencesFromResource(
        HelperResource.create("META-INF/services/example.Service", "agent/providers", false));
    collector.prune();

    assertThat(collector.getSortedHelperClasses()).containsExactly(provider);
    assertThat(loader.lookups).containsExactly("agent/providers", internalName + ".class");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "example/Provider",
        "example\\Provider",
        "example..Provider",
      })
  void shouldRejectMalformedProviderNames(String provider) {
    RecordingClassLoader loader = new RecordingClassLoader("agent/providers", provider);
    ReferenceCollector collector = new ReferenceCollector(s -> false, loader);

    assertThatExceptionOfType(MuzzleCompilationException.class)
        .isThrownBy(() ->
            collector.collectReferencesFromResource(
                HelperResource.create(
                    "META-INF/services/example.Service", "agent/providers", false)))
        .withMessage("Invalid provider name in resource agent/providers: '" + provider + "'");
    assertThat(loader.lookups).containsExactly("agent/providers");
  }

  @Test
  public void shouldIgnoreArbitraryResourceFile() {
    RecordingClassLoader loader = new RecordingClassLoader("agent/providers", "../not.a.Provider");
    ReferenceCollector collector = new ReferenceCollector(s -> false, loader);
    collector.collectReferencesFromResource(
        HelperResource.create("application.properties", "agent/providers", false));
    collector.prune();

    assertThat(collector.getReferences()).isEmpty();
    assertThat(collector.getSortedHelperClasses()).isEmpty();
    assertThat(loader.lookups).isEmpty();
  }

  @Test
  public void shouldCollectVirtualFields() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(VirtualFieldTestClasses.ValidAdvice.class.getName());
    collector.prune();

    VirtualFieldMappings virtualFieldMappings = collector.getVirtualFieldMappings();
    assertThat(virtualFieldMappings.getMappings())
        .containsExactlyInAnyOrder(
            new Mapping(VirtualFieldTestClasses.Key1.class.getName(), Context.class.getName(), ""),
            new Mapping(
                VirtualFieldTestClasses.Key2.class.getName(),
                Context.class.getName(),
                "namedField"));
  }

  @Test
  public void shouldCollectMultipleVirtualFieldsForSingleClass() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(
        VirtualFieldTestClasses.TwoVirtualFieldsInTheSameClassAdvice.class.getName());
    collector.prune();

    VirtualFieldMappings virtualFieldMappings = collector.getVirtualFieldMappings();
    assertThat(virtualFieldMappings.getMappings())
        .containsExactlyInAnyOrder(
            new Mapping(VirtualFieldTestClasses.Key1.class.getName(), Context.class.getName(), ""),
            new Mapping(
                VirtualFieldTestClasses.Key1.class.getName(), State.class.getName(), "namedField"));
  }

  @Test
  public void shouldCollectVirtualFieldsFromStaticInitializers() {
    ReferenceCollector collector = new ReferenceCollector(s -> s.endsWith("$Helper"));
    collector.collectReferencesFromAdvice(
        VirtualFieldTestClasses.VirtualFieldInStaticInitializerAdvice.class.getName());
    collector.prune();

    VirtualFieldMappings virtualFieldMappings = collector.getVirtualFieldMappings();
    assertThat(virtualFieldMappings.getMappings())
        .containsExactlyInAnyOrder(
            new Mapping(VirtualFieldTestClasses.Key1.class.getName(), Context.class.getName(), ""),
            new Mapping(VirtualFieldTestClasses.Key2.class.getName(), Context.class.getName(), ""));
  }

  @ParameterizedTest
  @MethodSource
  public void shouldNotCollectVirtualFieldsForInvalidScenario(String adviceClassName) {
    ReferenceCollector collector = new ReferenceCollector(s -> false);

    assertThatExceptionOfType(MuzzleCompilationException.class)
        .isThrownBy(() -> {
          collector.collectReferencesFromAdvice(adviceClassName);
          collector.prune();
        });
  }

  @SuppressWarnings("unused")
  private static List<Arguments> shouldNotCollectVirtualFieldsForInvalidScenario() {
    return unmodifiableList(
        asList(
            argumentSet(
                "passing arbitrary variables or parameters to VirtualField.find()",
                VirtualFieldTestClasses.NotUsingClassRefAdvice.class.getName()),
            argumentSet(
                "storing class ref in a local var",
                VirtualFieldTestClasses.PassingVariableAdvice.class.getName()),
            argumentSet(
                "using array type as the field owner type",
                VirtualFieldTestClasses.UsingArrayAsOwnerAdvice.class.getName()),
            argumentSet(
                "using primitive type as the field owner type",
                VirtualFieldTestClasses.UsingPrimitiveAsOwnerAdvice.class.getName()),
            argumentSet(
                "using primitive type as the field type",
                VirtualFieldTestClasses.UsingPrimitiveAsFieldAdvice.class.getName())));
  }

  @Test
  public void shouldCollectArrayVirtualField() {
    ReferenceCollector collector = new ReferenceCollector(s -> false);
    collector.collectReferencesFromAdvice(
        VirtualFieldTestClasses.UsingArrayAsFieldAdvice.class.getName());
    collector.prune();

    VirtualFieldMappings virtualFieldMappings = collector.getVirtualFieldMappings();
    assertThat(virtualFieldMappings.getMappings())
        .containsExactly(
            new Mapping(
                VirtualFieldTestClasses.Key1.class.getName(),
                Type.getType(Context[].class).getClassName(),
                ""));
  }

  private static void assertHelperSuperClassMethod(ClassRef reference, boolean isAbstract) {
    assertMethod(
        reference,
        "abstractMethod",
        "()I",
        VisibilityFlag.PROTECTED,
        OwnershipFlag.NON_STATIC,
        isAbstract ? ManifestationFlag.ABSTRACT : ManifestationFlag.NON_FINAL);
  }

  private static void assertHelperInterfaceMethod(ClassRef reference, boolean isAbstract) {
    assertMethod(
        reference,
        "foo",
        "()V",
        VisibilityFlag.PUBLIC,
        OwnershipFlag.NON_STATIC,
        isAbstract ? ManifestationFlag.ABSTRACT : ManifestationFlag.NON_FINAL);
  }

  private static void assertMethod(
      ClassRef reference, String methodName, String methodDesc, Flag... flags) {
    MethodRef method = findMethod(reference, methodName, methodDesc);
    assertThat(method).isNotNull();
    assertThat(method.getFlags()).containsExactlyInAnyOrder(flags);
  }

  private static MethodRef findMethod(ClassRef reference, String methodName, String methodDesc) {
    for (MethodRef method : reference.getMethods()) {
      if (method.getName().equals(methodName) && method.getDescriptor().equals(methodDesc)) {
        return method;
      }
    }
    return null;
  }

  private static void assertField(ClassRef reference, String fieldName, Flag... flags) {
    FieldRef field = findField(reference, fieldName);
    assertThat(field).isNotNull();
    assertThat(field.getFlags()).containsExactly(flags);
  }

  private static FieldRef findField(ClassRef reference, String fieldName) {
    for (FieldRef field : reference.getFields()) {
      if (field.getName().equals(fieldName)) {
        return field;
      }
    }
    return null;
  }

  private static class RecordingClassLoader extends ClassLoader {
    private final Map<String, URL> resources = new LinkedHashMap<>();
    private final List<String> lookups = new ArrayList<>();

    RecordingClassLoader(String resource, String content) {
      super(ReferenceCollectorTest.class.getClassLoader());
      resources.put(resource, ByteArrayUrl.create(resource, content.getBytes(UTF_8)));
    }

    @Override
    public URL getResource(String name) {
      lookups.add(name);
      URL resource = resources.get(name);
      return resource != null ? resource : super.getResource(name);
    }
  }
}
