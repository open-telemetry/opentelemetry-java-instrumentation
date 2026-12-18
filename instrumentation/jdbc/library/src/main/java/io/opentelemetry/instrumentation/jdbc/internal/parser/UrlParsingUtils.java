/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal.parser;

import static java.util.Collections.emptyMap;
import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTargetBuilder;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/**
 * Utility methods for parsing JDBC URLs.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class UrlParsingUtils {

  private static final int MIN_PORT = 1;
  private static final int MAX_PORT = 65535;
  private static final Logger logger = Logger.getLogger(UrlParsingUtils.class.getName());

  // Source: Regular Expressions Cookbook 2nd edition - 8.17.
  // Matches Standard, Mixed or Compressed notation in a wider body of text
  public static final Pattern IPV6_PATTERN =
      Pattern.compile(
          // Non Compressed
          "(?:(?:(?:[A-F0-9]{1,4}:){6}"
              // Compressed with at most 6 colons
              + "|(?=(?:[A-F0-9]{0,4}:){0,6}"
              // and 4 bytes and anchored
              + "(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?![:.\\w]))"
              // and at most 1 double colon
              + "(([0-9A-F]{1,4}:){0,5}|:)((:[0-9A-F]{1,4}){1,5}:|:)"
              // Compressed with 7 colons and 5 numbers
              + "|::(?:[A-F0-9]{1,4}:){5})"
              // 255.255.255.
              + "(?:(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])\\.){3}"
              // 255
              + "(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)"
              // Standard
              + "|(?:[A-F0-9]{1,4}:){7}[A-F0-9]{1,4}"
              // Compressed with at most 7 colons and anchored
              + "|(?=(?:[A-F0-9]{0,4}:){0,7}[A-F0-9]{0,4}(?![:.\\w]))"
              // and at most 1 double colon
              + "(([0-9A-F]{1,4}:){1,7}|:)((:[0-9A-F]{1,4}){1,7}|:)"
              // Compressed with 8 colons
              + "|(?:[A-F0-9]{1,4}:){7}:|:(:[A-F0-9]{1,4}){7})(?![:.\\w])",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern ADDRESS_HOST_PATTERN =
      Pattern.compile("\\(\\s*host\\s*=\\s*([^)]*?)\\s*\\)", Pattern.CASE_INSENSITIVE);
  private static final Pattern ADDRESS_PORT_PATTERN =
      Pattern.compile("\\(\\s*port\\s*=\\s*([^)]*?)\\s*\\)", Pattern.CASE_INSENSITIVE);
  private static final Pattern ADDRESS_ENTRY_PATTERN =
      Pattern.compile("^address\\s*=", Pattern.CASE_INSENSITIVE);
  private static final Pattern SERVER_INSTANCE_SEPARATOR = Pattern.compile("\\\\|%5[cC]");

  private UrlParsingUtils() {}

  /**
   * Split a JDBC URL parameter string into key-value pairs. Server endpoint parameters are
   * normalized before decoding.
   *
   * @param query the query string
   * @param separator the separator between pairs (e.g., "&amp;" or ";")
   * @return a map of key-value pairs with lowercase keys
   */
  public static Map<String, String> splitQuery(String query, String separator) {
    return splitQuery(query, separator, key -> key.toLowerCase(Locale.ROOT));
  }

  // Source: https://stackoverflow.com/a/13592567
  @SuppressWarnings("PreferCharsetOverload") // URLDecoder.decode accepts Charset since 10
  static Map<String, String> splitQuery(
      String query, String separator, UnaryOperator<String> normalizeKey) {
    if (query == null || query.isEmpty()) {
      return emptyMap();
    }
    Map<String, String> queryPairs = new LinkedHashMap<>();
    String[] pairs = query.split(separator);
    for (String pair : pairs) {
      try {
        int idx = pair.indexOf("=");
        String key =
            normalizeKey.apply(idx > 0 ? URLDecoder.decode(pair.substring(0, idx), "UTF-8") : pair);
        if (!queryPairs.containsKey(key)) {
          String value = idx > 0 && pair.length() > idx + 1 ? pair.substring(idx + 1) : null;
          if (value != null) {
            if ("servername".equals(key)) {
              Matcher instanceSeparator = SERVER_INSTANCE_SEPARATOR.matcher(value);
              int hostEnd = instanceSeparator.find() ? instanceSeparator.start() : value.length();
              value =
                  value.substring(0, hostEnd).toLowerCase(Locale.ROOT) + value.substring(hostEnd);
            } else if ("failoverpartner".equals(key) || "instancename".equals(key)) {
              value = value.toLowerCase(Locale.ROOT);
            }
          }
          queryPairs.put(key, value == null ? null : URLDecoder.decode(value, "UTF-8"));
        }
      } catch (UnsupportedEncodingException ignored) {
        // Ignore.
      }
    }
    return queryPairs;
  }

  static boolean startsWithIgnoreCase(String value, String prefix) {
    return value.regionMatches(true, 0, prefix, 0, prefix.length());
  }

  /**
   * Parse an integer value, returning null if parsing fails.
   *
   * @param value the string value to parse
   * @return the parsed integer, or null if parsing fails
   */
  @Nullable
  public static Integer parsePort(@Nullable String value) {
    if (value == null) {
      return null;
    }
    try {
      return Integer.parseInt(value);
    } catch (NumberFormatException e) {
      logger.log(FINE, e.getMessage(), e);
      return null;
    }
  }

  /** Append a host and optional port, adding brackets around an unbracketed IPv6 address. */
  static void appendHostPort(StringBuilder builder, String host, @Nullable Integer port) {
    // Brackets keep an IPv6 literal unambiguous when a port follows.
    if (host.contains(":") && !host.startsWith("[")) {
      builder.append('[');
      builder.append(host);
      builder.append(']');
    } else {
      builder.append(host);
    }
    if (port != null) {
      builder.append(':');
      builder.append(port);
    }
  }

  private static void appendServerAddress(
      StringBuilder builder, String host, @Nullable Integer port) {
    if (port == null) {
      builder.append(host);
      return;
    }
    appendHostPort(builder, host, port);
  }

  /**
   * Extract parameters from a JDBC URL.
   *
   * @param jdbcUrl the JDBC URL
   * @param startDelimiter the delimiter marking the start of parameters (";" or "?")
   * @param splitSeparator the separator between parameters (";" or "&amp;")
   * @return a map of parameter key-value pairs
   */
  public static Map<String, String> extractParams(
      String jdbcUrl, String startDelimiter, String splitSeparator) {
    int paramLoc = jdbcUrl.indexOf(startDelimiter);
    if (paramLoc < 0) {
      return emptyMap();
    }
    return splitQuery(jdbcUrl.substring(paramLoc + 1), splitSeparator);
  }

  /**
   * Extract semicolon-delimited URL parameters from a JDBC URL.
   *
   * @param jdbcUrl the JDBC URL containing parameters after semicolon
   * @return a map of parameter key-value pairs
   */
  public static Map<String, String> extractSemicolonParams(String jdbcUrl) {
    return extractParams(jdbcUrl, ";", ";");
  }

  /**
   * Extract query-style URL parameters from a JDBC URL.
   *
   * @param jdbcUrl the JDBC URL containing parameters after "?"
   * @param separator the parameter separator (typically "&amp;")
   * @return a map of parameter key-value pairs
   */
  public static Map<String, String> extractQueryParams(String jdbcUrl, String separator) {
    return extractParams(jdbcUrl, "?", separator);
  }

  /**
   * Extract subtype from a JDBC URL of the form "type:subtype://...".
   *
   * <p>For example, "mysql:aurora://host:port/db" returns "aurora", "oceanbase:oracle://host/db"
   * returns "oracle".
   *
   * @param jdbcUrl the JDBC URL
   * @return the subtype, or null if no subtype is present
   */
  @Nullable
  public static String extractSubtype(String jdbcUrl) {
    int protoLoc = jdbcUrl.indexOf("://");
    int typeEndLoc = jdbcUrl.indexOf(':');
    if (protoLoc > 0 && typeEndLoc > 0 && typeEndLoc < protoLoc) {
      return jdbcUrl.substring(typeEndLoc + 1, protoLoc);
    }
    return null;
  }

  /**
   * Find the index of the first occurrence of any of the specified characters.
   *
   * @param str the string to search
   * @param chars the characters to search for
   * @return the index of the first occurrence, or -1 if none found
   */
  public static int indexOfAny(String str, char... chars) {
    return indexOfAny(str, 0, chars);
  }

  static int indexOfAny(String str, int fromIndex, char... chars) {
    for (int i = Math.max(fromIndex, 0); i < str.length(); i++) {
      char c = str.charAt(i);
      for (char match : chars) {
        if (c == match) {
          return i;
        }
      }
    }
    return -1;
  }

  /** Extract the authority from a URL-shaped JDBC connection string. */
  @Nullable
  public static String extractAuthority(String url) {
    int protoLoc = url.indexOf("://");
    if (protoLoc < 0) {
      return null;
    }
    int start = protoLoc + 3;
    int end = indexOfAny(url, start, '/', '?', '#');
    return end < 0 ? url.substring(start) : url.substring(start, end);
  }

  /** Extract the authority from a JDBC URL with semicolon-delimited connection properties. */
  @Nullable
  public static String extractSemicolonAuthority(String url) {
    String authority = extractAuthority(url);
    if (authority == null) {
      return null;
    }
    int semicolon = authority.indexOf(';');
    return semicolon < 0 ? authority : authority.substring(0, semicolon);
  }

  private static String stripUserInfo(String authority) {
    // address=(...) credentials use key/value syntax, where '@' belongs to the value.
    if (!isUrlShapedAuthority(authority)) {
      return authority;
    }
    int at = authority.lastIndexOf('@');
    return at < 0 ? authority : authority.substring(at + 1);
  }

  private static boolean isUrlShapedAuthority(String authority) {
    return authority.indexOf('(') < 0;
  }

  /** Returns whether an extracted authority contains more than one configured target. */
  public static boolean hasMultipleTargets(String authority) {
    return splitHostList(stripUserInfo(authority)).size() > 1;
  }

  // IPv6 brackets and address=(...) blocks may contain commas.
  static List<String> splitHostList(String hostList) {
    List<String> entries = new ArrayList<>();
    int depth = 0;
    int start = 0;
    for (int i = 0; i < hostList.length(); i++) {
      char c = hostList.charAt(i);
      if (c == '[' || c == '(') {
        depth++;
      } else if (c == ']' || c == ')') {
        depth--;
      } else if (c == ',' && depth <= 0) {
        entries.add(hostList.substring(start, i));
        start = i + 1;
      }
    }
    entries.add(hostList.substring(start));
    return entries;
  }

  @Nullable
  private static String sanitizeHostEntry(String entry) {
    String host = entry.trim();
    if (!ADDRESS_ENTRY_PATTERN.matcher(host).find()) {
      return host.indexOf('=') < 0 && isValidHostPort(host) ? host : null;
    }

    HostPort endpoint = extractAddressHostPort(host);
    if (endpoint == null) {
      return null;
    }
    StringBuilder sanitized =
        new StringBuilder("address=(host=").append(endpoint.host()).append(')');
    if (endpoint.port() != null) {
      sanitized.append("(port=").append(endpoint.port()).append(')');
    }
    return sanitized.toString();
  }

  private static boolean isValidHostPort(String value) {
    if (value.isEmpty() || value.indexOf('=') >= 0) {
      return false;
    }
    int closingBracket = value.startsWith("[") ? value.indexOf(']') : -1;
    if (closingBracket >= 0) {
      String rest = value.substring(closingBracket + 1);
      return rest.isEmpty() || (rest.startsWith(":") && isValidPort(rest.substring(1)));
    }
    int firstColon = value.indexOf(':');
    int lastColon = value.lastIndexOf(':');
    if (firstColon != lastColon) {
      return ServerTargetBuilder.isValidHost(value);
    }
    return firstColon < 0 || (firstColon > 0 && isValidPort(value.substring(firstColon + 1)));
  }

  static boolean isValidPort(String value) {
    if (value.isEmpty()) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c < '0' || c > '9') {
        return false;
      }
    }
    Integer port = parsePort(value);
    return port != null && port >= MIN_PORT && port <= MAX_PORT;
  }

  /** Sanitize a comma-separated host list, returning {@code null} when it is not valid. */
  // visible for testing
  @Nullable
  public static String sanitizeHostList(String authority) {
    String hostList = stripUserInfo(authority);
    List<String> entries = splitHostList(hostList);
    if (entries.size() < 2) {
      return null;
    }
    StringBuilder group = new StringBuilder();
    for (String entry : entries) {
      String host = sanitizeHostEntry(entry);
      if (host == null || host.indexOf('@') >= 0) {
        // Do not risk reporting unrecognized credential text as a host.
        return null;
      }
      if (group.length() > 0) {
        group.append(',');
      }
      group.append(host);
    }
    return group.toString();
  }

  /** Parse and normalize a comma-separated configured server group. */
  @Nullable
  public static ServerTarget parseServerTargetGroup(
      String authority, @Nullable Integer defaultPort) {
    String sanitized = sanitizeHostList(authority);
    if (sanitized == null) {
      return null;
    }

    List<String> entries = splitHostList(sanitized);
    List<HostPort> endpoints = new ArrayList<>();
    boolean hasSpecialTarget = defaultPort == null;
    for (String entry : entries) {
      HostPort endpoint = extractSanitizedHostPort(entry);
      if (endpoint == null) {
        return null;
      }
      endpoints.add(endpoint);
      if (endpoint.host().startsWith("/") || endpoint.host().indexOf('\\') >= 0) {
        hasSpecialTarget = true;
      }
    }
    if (!hasSpecialTarget) {
      ServerTargetBuilder builder = ServerTarget.builder(defaultPort);
      for (HostPort endpoint : endpoints) {
        builder.addEndpoint(endpoint.host(), endpoint.port() == null ? -1 : endpoint.port());
      }
      return builder.build();
    }

    for (HostPort endpoint : endpoints) {
      String host = endpoint.host();
      if (host.startsWith("/")) {
        if (ServerTarget.unixSocket(host) == null) {
          return null;
        }
        continue;
      }
      int instanceStart = host.indexOf('\\');
      String networkHost = instanceStart < 0 ? host : host.substring(0, instanceStart);
      if (!ServerTargetBuilder.isValidHost(networkHost)) {
        return null;
      }
    }
    return ServerTarget.create(
        renderSpecialServerAddressGroup(entries, endpoints, defaultPort), null);
  }

  private static String renderSpecialServerAddressGroup(
      List<String> entries, List<HostPort> endpoints, @Nullable Integer defaultPort) {
    boolean hasNonDefaultPort = false;
    for (int i = 0; i < endpoints.size(); i++) {
      HostPort endpoint = endpoints.get(i);
      if (endpoint.host().startsWith("/")) {
        return joinFirstEndpoints(entries);
      }
      Integer effectivePort = endpoint.port();
      if (effectivePort == null && defaultPort != null) {
        if (endpoint.host().indexOf('\\') < 0) {
          effectivePort = defaultPort;
        }
      }
      endpoints.set(i, new HostPort(endpoint.host(), effectivePort, endpoint.ipv6Address()));
      if (defaultPort != null && effectivePort != null && !defaultPort.equals(effectivePort)) {
        hasNonDefaultPort = true;
      }
    }
    StringBuilder address = new StringBuilder();
    for (int i = 0; i < endpoints.size() && i < ServerTargetBuilder.MAX_ENDPOINTS; i++) {
      HostPort endpoint = endpoints.get(i);
      if (address.length() > 0) {
        address.append(',');
      }
      appendServerAddress(
          address,
          endpoint.host(),
          defaultPort == null || hasNonDefaultPort ? endpoint.port() : null);
    }
    return address.toString();
  }

  private static String joinFirstEndpoints(List<String> entries) {
    StringBuilder address = new StringBuilder();
    for (int i = 0; i < entries.size() && i < ServerTargetBuilder.MAX_ENDPOINTS; i++) {
      if (address.length() > 0) {
        address.append(',');
      }
      address.append(entries.get(i));
    }
    return address.toString();
  }

  @Nullable
  private static HostPort extractSanitizedHostPort(String entry) {
    if (!ADDRESS_ENTRY_PATTERN.matcher(entry).find()) {
      return extractHostPort(entry);
    }
    return extractAddressHostPort(entry);
  }

  @Nullable
  static HostPort extractAddressHostPort(String entry) {
    Matcher hostMatcher = ADDRESS_HOST_PATTERN.matcher(entry);
    if (!hostMatcher.find()) {
      return null;
    }
    String host = hostMatcher.group(1).trim();
    if (!isValidHostPort(host) || hostMatcher.find()) {
      return null;
    }
    Matcher portMatcher = ADDRESS_PORT_PATTERN.matcher(entry);
    Integer port = null;
    if (portMatcher.find()) {
      String value = portMatcher.group(1).trim();
      if (!isValidPort(value) || portMatcher.find()) {
        return null;
      }
      port = Integer.valueOf(value);
    }
    return new HostPort(stripIpv6Brackets(host), port, host.indexOf(':') >= 0 ? host : null);
  }

  /**
   * Result of parsing a server string into host and port components.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  public static final class HostPort {
    private final String host;
    @Nullable private final Integer port;
    @Nullable private final String ipv6Address;

    HostPort(String host, @Nullable Integer port, @Nullable String ipv6Address) {
      this.host = host;
      this.port = port;
      this.ipv6Address = ipv6Address;
    }

    /** The host, with IPv6 addresses unbracketed. */
    public String host() {
      return host;
    }

    /** The port, or null if not specified. */
    @Nullable
    public Integer port() {
      return port;
    }

    /** The raw IPv6 address match (without brackets), or null if not IPv6. */
    @Nullable
    public String ipv6Address() {
      return ipv6Address;
    }
  }

  /**
   * Extract host and port from a server string, handling IPv6 addresses. Supports formats: host,
   * host:port, [ipv6], [ipv6]:port, ipv6.
   *
   * <p>The returned host never carries the enclosing brackets of a literal IPv6 address, matching
   * the {@code server.address} semantic convention, which holds the address alone.
   *
   * @param serverName the server string to parse
   * @return the extracted host and port
   */
  public static HostPort extractHostPort(String serverName) {
    Matcher ipv6Matcher = IPV6_PATTERN.matcher(serverName);
    boolean isIpv6 = ipv6Matcher.find();
    String ipv6Address = isIpv6 ? ipv6Matcher.group(0) : null;

    int portLoc = -1;
    if (isIpv6) {
      if (serverName.startsWith("[")) {
        portLoc = serverName.indexOf("]:") + 1;
      }
    } else {
      portLoc = serverName.indexOf(":");
    }

    Integer port = null;
    if (portLoc > 0) {
      port = parsePort(serverName.substring(portLoc + 1));
      serverName = serverName.substring(0, portLoc);
    }

    return new HostPort(stripIpv6Brackets(serverName), port, ipv6Address);
  }

  /**
   * Remove the enclosing brackets from a literal IPv6 address, e.g. {@code [::1]} becomes {@code
   * ::1}. Any other value is returned unchanged.
   *
   * @param host the host to unbracket
   * @return the host without enclosing brackets
   */
  public static String stripIpv6Brackets(String host) {
    if (host.length() > 1 && host.charAt(0) == '[' && host.endsWith("]")) {
      return host.substring(1, host.length() - 1);
    }
    return host;
  }

  /**
   * Lightweight wrapper for URL parameters that provides cleaner access patterns.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  public static final class UrlParams {
    private static final UrlParams EMPTY = new UrlParams(emptyMap());

    private final Map<String, String> params;

    private UrlParams(Map<String, String> params) {
      this.params = params;
    }

    /** Parse semicolon-delimited parameters (e.g., "user=foo;password=bar"). */
    public static UrlParams fromSemicolon(@Nullable String paramString) {
      if (paramString == null || paramString.isEmpty()) {
        return EMPTY;
      }
      return new UrlParams(splitQuery(paramString, ";"));
    }

    /** Get parameter value, or null if not present. */
    @Nullable
    public String get(String key) {
      return params.get(key);
    }

    /** Get parameter value, or default if not present. */
    public String getOrDefault(String key, String defaultValue) {
      String value = params.get(key);
      return value != null ? value : defaultValue;
    }
  }
}
