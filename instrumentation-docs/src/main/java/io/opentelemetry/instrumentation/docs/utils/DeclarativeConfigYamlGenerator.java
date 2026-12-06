/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.docs.utils;

import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.emptySet;
import static java.util.Objects.requireNonNull;

import io.opentelemetry.instrumentation.docs.internal.ConfigurationOption;
import io.opentelemetry.instrumentation.docs.internal.ConfigurationType;
import io.opentelemetry.instrumentation.docs.internal.DeclarativeSchema;
import io.opentelemetry.instrumentation.docs.internal.InstrumentationModule;
import io.opentelemetry.instrumentation.docs.internal.SharedConfigurationRegistry;
import java.io.BufferedWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

/**
 * Generates a declarative configuration YAML file showing all available instrumentation
 * configurations.
 */
public class DeclarativeConfigYamlGenerator {

  /** Maximum line length for YAML output including indentation. */
  private static final int MAX_LINE_LENGTH = 100;

  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  /**
   * Wrapper class to hold a value, its description, and (for structured lists) the schema of a
   * single list entry, for YAML output.
   */
  private record ConfigValue(
      Object value, String description, @Nullable DeclarativeSchema schema) {}

  /** Used to render individual scalar values so they are always valid YAML. */
  private static final Yaml SCALAR_YAML = new Yaml();

  /**
   * Generates a declarative configuration YAML file from instrumentation modules and the global
   * configurations of the {@link SharedConfigurationRegistry}.
   *
   * @param modules the list of instrumentation modules
   * @param writer the writer to output the YAML to
   * @throws IOException if an I/O error occurs
   */
  public static void generateConfigurationYaml(
      List<InstrumentationModule> modules, BufferedWriter writer) throws IOException {
    generateConfigurationYaml(
        modules,
        List.copyOf(SharedConfigurationRegistry.getInstance().globalConfigurations().values()),
        writer);
  }

  /**
   * Generates a declarative configuration YAML file from instrumentation modules and global
   * configurations.
   *
   * @param modules the list of instrumentation modules
   * @param globalConfigurations configurations read by the agent or the instrumentation API itself
   *     rather than by a specific module, included regardless of the modules
   * @param writer the writer to output the YAML to
   * @throws IOException if an I/O error occurs
   */
  // Visible for testing
  static void generateConfigurationYaml(
      List<InstrumentationModule> modules,
      List<ConfigurationOption> globalConfigurations,
      BufferedWriter writer)
      throws IOException {

    Map<String, Object> configTree = buildConfigTree(modules, globalConfigurations);

    writeYaml(configTree, writer, 0);
  }

  /**
   * Builds a nested tree structure from all configurations.
   *
   * @param modules the list of instrumentation modules
   * @param globalConfigurations configurations included regardless of the modules
   * @return the configuration tree
   */
  private static Map<String, Object> buildConfigTree(
      List<InstrumentationModule> modules, List<ConfigurationOption> globalConfigurations) {
    Map<String, List<SourcedConfig>> configs = new TreeMap<>();
    for (ConfigurationOption config : globalConfigurations) {
      addConfig(configs, config, "Global configuration", "global");
    }
    // Global definitions are authoritative, including their descriptions and defaults.
    Set<String> globalNames = new HashSet<>(configs.keySet());
    for (InstrumentationModule module : modules) {
      String displayName = module.getMetadata().getDisplayName();
      String source =
          displayName == null || displayName.isBlank()
              ? module.getInstrumentationName()
              : displayName;
      for (ConfigurationOption config : module.getMetadata().getConfigurations()) {
        if (!globalNames.contains(config.declarativeName())) {
          addConfig(configs, config, source, module.getInstrumentationName());
        }
      }
    }

    Map<String, Object> tree = new TreeMap<>();
    configs.forEach((name, entries) ->
        insertIntoTree(tree, "instrumentation/development." + name, mergeConfigs(name, entries)));
    return tree;
  }

  private static void addConfig(
      Map<String, List<SourcedConfig>> configs,
      ConfigurationOption config,
      String source,
      String moduleName) {
    String declarativeName = config.declarativeName();
    if (declarativeName == null || declarativeName.isBlank()) {
      return;
    }

    // The example is meant to be copied, so it only contains keys that are safe to set to the
    // value shown. A deprecated key, or a key whose absence means falling back to another setting,
    // can change behavior (or log a deprecation warning) merely by being present.
    if (config.isDeprecated() || config.defaultValue() == null) {
      return;
    }
    configs
        .computeIfAbsent(declarativeName, unused -> new ArrayList<>())
        .add(new SourcedConfig(source, moduleName, config));
  }

  private static ConfigValue mergeConfigs(String name, List<SourcedConfig> entries) {
    entries.sort(
        Comparator.comparing(SourcedConfig::source).thenComparing(SourcedConfig::moduleName));
    ConfigurationOption first = entries.get(0).config();
    Object value = convertValue(first);
    Map<String, Set<String>> descriptionsBySource = new TreeMap<>();
    for (SourcedConfig entry : entries) {
      descriptionsBySource
          .computeIfAbsent(entry.source(), unused -> new TreeSet<>())
          .add(entry.config().description().strip());
    }
    Map<String, Set<String>> sourcesByDescription = new TreeMap<>();
    for (SourcedConfig entry : entries) {
      ConfigurationOption config = entry.config();
      if (declarativeType(first) != declarativeType(config)
          || !value.equals(convertValue(config))
          || !Objects.equals(first.declarativeSchema(), config.declarativeSchema())) {
        throw new IllegalArgumentException(
            "Conflicting defaults, declarative types, or schemas for "
                + name
                + " in "
                + entries.get(0).moduleName()
                + " and "
                + entry.moduleName());
      }
      String source = entry.source();
      // Several versions of a library can have the same display name but different behavior.
      if (requireNonNull(descriptionsBySource.get(source)).size() > 1) {
        source += " (" + entry.moduleName() + ")";
      }
      sourcesByDescription
          .computeIfAbsent(config.description().strip(), unused -> new TreeSet<>())
          .add(source);
    }
    String description;
    if (sourcesByDescription.size() == 1) {
      description = sourcesByDescription.keySet().iterator().next();
    } else {
      // Keep each distinct description once, qualified by all modules to which it applies.
      List<String> descriptions = new ArrayList<>();
      sourcesByDescription.forEach(
          (text, sources) -> descriptions.add(String.join(", ", sources) + ":\n" + text));
      Collections.sort(descriptions);
      description = String.join("\n\n", descriptions);
    }
    return new ConfigValue(
        value, description, isStructuredList(first) ? first.declarativeSchema() : null);
  }

  private static ConfigurationType declarativeType(ConfigurationOption config) {
    return config.declarativeType() != null ? config.declarativeType() : config.type();
  }

  /**
   * Inserts a configuration into the tree structure.
   *
   * @param tree the tree to insert into
   * @param path the declarative path (e.g., "instrumentation.java.grpc.emit_message_events")
   * @param configValue the merged configuration value and description
   */
  @SuppressWarnings("unchecked")
  private static void insertIntoTree(
      Map<String, Object> tree, String path, ConfigValue configValue) {

    // Split path by dots (but not /development suffix)
    String[] parts = path.split("\\.");

    // Filter out empty parts to avoid empty keys in YAML
    List<String> filteredParts = new ArrayList<>();
    for (String part : parts) {
      if (!part.isEmpty()) {
        filteredParts.add(part);
      }
    }

    if (filteredParts.isEmpty()) {
      return;
    }

    Map<String, Object> current = tree;

    // Navigate/create tree structure up to the last part
    for (int i = 0; i < filteredParts.size() - 1; i++) {
      String part = filteredParts.get(i);
      current.putIfAbsent(part, new TreeMap<String, Object>());
      Object next = current.get(part);
      if (!(next instanceof Map)) {
        // This shouldn't happen, but handle it
        Map<String, Object> newMap = new TreeMap<>();
        current.put(part, newMap);
        current = newMap;
      } else {
        current = (Map<String, Object>) next;
      }
    }

    // Insert the final key with its value and description
    String lastPart = filteredParts.get(filteredParts.size() - 1);
    current.put(lastPart, configValue);
  }

  /**
   * Returns whether the declarative form of a configuration is a list of objects. The flat {@code
   * type} describes the system property (e.g. {@code map} for the {@code target=service_name}
   * server service mapping), so the declarative shape can differ and is then marked by {@code
   * declarative_type}.
   *
   * @param config the configuration option
   * @return true if the declarative form is a structured list
   */
  private static boolean isStructuredList(ConfigurationOption config) {
    return config.type() == ConfigurationType.STRUCTURED_LIST
        || config.declarativeType() == ConfigurationType.STRUCTURED_LIST;
  }

  /**
   * Converts a configuration's default value to the appropriate type.
   *
   * @param config the configuration option
   * @return the converted value
   */
  private static Object convertValue(ConfigurationOption config) {
    String defaultValue = config.defaultValue();
    // the flat type describes the system property, so prefer declarative_type when the declarative
    // form has a different shape (e.g. a comma-separated string for a flat list property)
    ConfigurationType type = declarativeType(config);

    // A structured list always defaults to an empty list; the shape of an entry is documented in
    // the comment block written above the key rather than emitted as (non-default) sample config.
    if (isStructuredList(config)) {
      return emptyList();
    }

    if (defaultValue == null || defaultValue.isEmpty() || defaultValue.equals("null")) {
      return switch (type) {
        case BOOLEAN -> false;
        case INT -> 0;
        case LIST -> emptyList();
        case MAP -> emptyMap();
        default -> "";
      };
    }

    return switch (type) {
      case BOOLEAN -> Boolean.parseBoolean(defaultValue);
      case INT -> {
        try {
          yield Integer.parseInt(defaultValue);
        } catch (NumberFormatException ignored) {
          yield 0;
        }
      }
      case LIST -> parseList(defaultValue);
      case MAP -> emptyMap();
      default -> defaultValue; // STRING
    };
  }

  /**
   * Parses a list from a string representation.
   *
   * @param value the string value
   * @return the parsed list
   */
  private static List<String> parseList(String value) {
    if (value.isEmpty() || value.equals("[]")) {
      return emptyList();
    }

    // Simple parsing - split by comma
    String trimmed = value.trim();
    if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
      trimmed = trimmed.substring(1, trimmed.length() - 1);
    }

    if (trimmed.isEmpty()) {
      return emptyList();
    }

    String[] parts = trimmed.split(",");
    List<String> result = new ArrayList<>();
    for (String part : parts) {
      result.add(part.trim());
    }
    return result;
  }

  /**
   * Writes the configuration tree as YAML.
   *
   * @param tree the configuration tree
   * @param writer the writer to output to
   * @param indent the current indentation level
   * @throws IOException if an I/O error occurs
   */
  private static void writeYaml(Map<String, Object> tree, BufferedWriter writer, int indent)
      throws IOException {

    List<String> keys = new ArrayList<>(tree.keySet());
    Collections.sort(keys);

    boolean first = true;
    for (String key : keys) {
      Object value = tree.get(key);

      // Extract ConfigValue if present
      String description = null;
      DeclarativeSchema schema = null;
      Object actualValue = value;
      if (value instanceof ConfigValue configValue) {
        description = configValue.description();
        schema = configValue.schema();
        actualValue = configValue.value();
      }

      List<String> commentLines = new ArrayList<>();
      if (description != null && !description.isEmpty()) {
        for (String line : description.split("\n")) {
          commentLines.addAll(wrapText(line.trim(), indent));
        }
      }
      if (schema != null && !schema.properties().isEmpty()) {
        commentLines.addAll(schemaCommentLines(key, schema, indent));
      }

      if (!commentLines.isEmpty()) {
        // Add blank line before comment (except for first entry)
        if (!first) {
          writer.write("\n");
        }
        for (String commentLine : commentLines) {
          writer.write("  ".repeat(indent));
          writer.write("#");
          if (!commentLine.isEmpty()) {
            writer.write(" ");
            writer.write(commentLine);
          }
          writer.write("\n");
        }
      }
      first = false;

      // Write key with indentation
      writer.write("  ".repeat(indent));
      writer.write(key);
      writer.write(":");

      if (actualValue instanceof Map) {
        // Safe to cast - the tree is built with Map<String, Object> structure
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) actualValue;
        if (map.isEmpty()) {
          writer.write(" {}\n");
        } else {
          writer.write("\n");
          writeYaml(map, writer, indent + 1);
        }
      } else if (actualValue instanceof List<?> list) {
        if (list.isEmpty()) {
          writer.write(" []\n");
        } else {
          writer.write("\n");
          for (Object item : list) {
            writer.write("  ".repeat(indent + 1));
            writer.write("- ");
            writer.write(formatValue(item));
            writer.write("\n");
          }
        }
      } else {
        writer.write(" ");
        writer.write(formatValue(actualValue));
        writer.write("\n");
      }
    }
  }

  /**
   * Documents the per-entry object shape of a structured list, since the emitted value is only the
   * empty-list default. Produces the property list followed by a sample entry, e.g.
   *
   * <pre>
   * Each list entry is an object with the following properties:
   *   target (string, required): Server address or complete configured target to match against.
   *   service_name (string): Logical server service name to record for matching targets.
   *   service_namespace (string): Logical server service namespace to record for matching targets.
   * Example:
   *   server_service_mapping:
   *     - target: payments.example.com
   *       service_name: payments
   *       service_namespace: checkout
   * </pre>
   *
   * @param key the configuration key the schema belongs to
   * @param schema the schema of a single list entry
   * @param indent the current indentation level
   * @return the comment lines, without their leading "# "
   */
  private static List<String> schemaCommentLines(String key, DeclarativeSchema schema, int indent) {

    List<String> lines = new ArrayList<>();
    Set<String> required =
        schema.required() == null ? emptySet() : new HashSet<>(schema.required());

    lines.add("Each list entry is an object with the following properties:");
    schema
        .properties()
        .forEach((name, property) -> {
          StringBuilder line = new StringBuilder(name).append(" (").append(property.type());
          if (required.contains(name)) {
            line.append(", required");
          }
          line.append(")");
          if (property.description() != null && !property.description().isBlank()) {
            line.append(": ").append(property.description().trim());
          }
          // Indent the property under the introduction line, hanging-indenting any
          // continuation lines so they don't read as separate properties.
          List<String> wrapped = wrapText(line.toString(), indent + 2);
          for (int i = 0; i < wrapped.size(); i++) {
            lines.add((i == 0 ? "  " : "    ") + wrapped.get(i));
          }
        });

    lines.add("Example:");
    lines.add("  " + key + ":");
    boolean firstProperty = true;
    for (Map.Entry<String, DeclarativeSchema.Property> entry : schema.properties().entrySet()) {
      // The first property carries the "- " sequence indicator; the rest align beneath it.
      lines.add(
          (firstProperty ? "    - " : "      ")
              + entry.getKey()
              + ": "
              + formatValue(exampleValue(entry.getKey(), entry.getValue())));
      firstProperty = false;
    }

    return lines;
  }

  /**
   * Returns the sample value to show for a schema property: its {@code example} when the metadata
   * provides one, otherwise its {@code default}, otherwise a placeholder built from its name.
   *
   * @param name the property name
   * @param property the property
   * @return the sample value
   */
  private static Object exampleValue(String name, DeclarativeSchema.Property property) {
    if (property.example() != null) {
      return property.example();
    }
    if (property.defaultValue() != null) {
      return property.defaultValue();
    }
    return "<" + name + ">";
  }

  /**
   * Wraps text to fit within the maximum line length.
   *
   * @param text the text to wrap
   * @param indent the indentation level
   * @return a list of wrapped lines
   */
  private static List<String> wrapText(String text, int indent) {
    List<String> lines = new ArrayList<>();

    // Calculate available width: MAX_LINE_LENGTH - (indent * 2 spaces) - "# "
    int indentChars = indent * 2;
    int prefixChars = 2; // "# "
    int availableWidth = MAX_LINE_LENGTH - indentChars - prefixChars;

    // If available width is too small, use minimum of 40 characters
    if (availableWidth < 40) {
      availableWidth = 40;
    }

    // If text fits within available width, return as-is
    if (text.length() <= availableWidth) {
      lines.add(text);
      return lines;
    }

    // Wrap at word boundaries
    String[] words = WHITESPACE.split(text);
    StringBuilder currentLine = new StringBuilder();

    for (String word : words) {
      // If adding this word would exceed the limit
      if (currentLine.length() + word.length() + 1 > availableWidth) {
        // If current line is not empty, save it and start a new line
        if (!currentLine.isEmpty()) {
          lines.add(currentLine.toString());
          currentLine = new StringBuilder(word);
        } else {
          lines.add(word);
        }
      } else {
        if (!currentLine.isEmpty()) {
          currentLine.append(" ");
        }
        currentLine.append(word);
      }
    }

    // Add remaining text
    if (!currentLine.isEmpty()) {
      lines.add(currentLine.toString());
    }

    return lines;
  }

  /**
   * Formats a value for YAML output.
   *
   * @param value the value to format
   * @return the formatted string
   */
  private static String formatValue(@Nullable Object value) {
    if (value == null) {
      return "\"\"";
    }
    if (value instanceof String str) {
      // Delegate to SnakeYAML so scalars that would otherwise be misinterpreted (e.g. "*",
      // "true", "null", leading "- ") are quoted, guaranteeing the output is valid YAML.
      return SCALAR_YAML.dump(str).strip();
    }
    if (value instanceof Boolean || value instanceof Number) {
      return value.toString();
    }
    if (value instanceof Map<?, ?> map && map.isEmpty()) {
      return "{}";
    }
    if (value instanceof Map<?, ?> || value instanceof List<?>) {
      DumperOptions options = new DumperOptions();
      options.setDefaultFlowStyle(DumperOptions.FlowStyle.FLOW);
      options.setSplitLines(false);
      return new Yaml(options).dump(value).strip();
    }
    return String.valueOf(value);
  }

  private record SourcedConfig(String source, String moduleName, ConfigurationOption config) {}

  private DeclarativeConfigYamlGenerator() {}
}
