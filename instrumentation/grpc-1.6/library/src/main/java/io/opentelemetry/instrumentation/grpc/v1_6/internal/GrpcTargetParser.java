/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6.internal;

import static java.util.logging.Level.FINE;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * Parses gRPC target strings into server address and port per the <a
 * href="https://grpc.github.io/grpc/core/md_doc_naming.html">gRPC Name Resolution spec</a> and <a
 * href="https://github.com/open-telemetry/semantic-conventions/pull/3317">semantic conventions</a>.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public class GrpcTargetParser {

  private static final Logger logger = Logger.getLogger(GrpcTargetParser.class.getName());

  @Nullable private static final Method getDefaultRegistryMethod;
  @Nullable private static final Method getDefaultSchemeMethod;
  @Nullable private static final Method getProviderForSchemeMethod;

  static {
    Method defaultRegistryMethod = null;
    Method defaultSchemeMethod = null;
    Method providerForSchemeMethod = null;
    try {
      Class<?> registryClass = Class.forName("io.grpc.NameResolverRegistry");
      defaultRegistryMethod = registryClass.getMethod("getDefaultRegistry");
      defaultSchemeMethod = registryClass.getMethod("getDefaultScheme");
      providerForSchemeMethod = registryClass.getMethod("getProviderForScheme", String.class);
    } catch (ClassNotFoundException | NoSuchMethodException ignored) {
      // NameResolverRegistry is available since gRPC 1.21
    }
    getDefaultRegistryMethod = defaultRegistryMethod;
    getDefaultSchemeMethod = defaultSchemeMethod;
    getProviderForSchemeMethod = providerForSchemeMethod;
  }

  @Nullable
  public static ParsedTarget parse(@Nullable String target) {
    return parseTarget(target, false);
  }

  @Nullable
  public static ParsedTarget parseComputedTarget(@Nullable String target) {
    return parseTarget(target, true);
  }

  @Nullable
  public static String createDnsTargetFromUri(@Nullable URI uri) {
    if (uri == null) {
      return null;
    }
    String authority = uri.getRawAuthority();
    if (authority == null) {
      return null;
    }
    int userInfoEnd = authority.lastIndexOf('@');
    if (userInfoEnd >= 0) {
      authority = authority.substring(userInfoEnd + 1);
    }
    authority = authority.replace("[", "%5B").replace("]", "%5D");
    return "dns:///" + authority;
  }

  @Nullable
  private static ParsedTarget parseTarget(@Nullable String target, boolean computedTarget) {
    if (target == null || target.isEmpty()) {
      return null;
    }

    int schemeEnd = target.indexOf("://");
    if (schemeEnd == -1) {
      // Bracketed IPv6 like "[::1]" or "[::1]:8080"
      if (target.startsWith("[")) {
        return parseHostPort(target);
      }
      // Check for single-colon scheme like "dns:endpoint" or "unix:/path"
      int colonIndex = target.indexOf(':');
      if (colonIndex == -1) {
        // No scheme, no port — just a host name
        return new ParsedTarget(target, null);
      }

      String originalScheme = target.substring(0, colonIndex);
      String scheme = originalScheme.toLowerCase(Locale.ROOT);
      if (isKnownScheme(scheme)) {
        return parseSingleColonScheme(scheme, target);
      }

      if (isValidScheme(originalScheme)) {
        if (computedTarget) {
          return new ParsedTarget(target, null);
        }
        ResolverSelection resolverSelection = getResolverSelection(scheme);
        if (resolverSelection.hasProvider) {
          return new ParsedTarget(target, null);
        }
        if (!"dns".equals(resolverSelection.defaultScheme)) {
          return new ParsedTarget(target, null);
        }
      }

      return parseHostPort(target);
    }

    String scheme = target.substring(0, schemeEnd).toLowerCase(Locale.ROOT);

    if ("dns".equals(scheme)) {
      return parseDnsScheme(target);
    }

    if ("unix".equals(scheme) || "unix-abstract".equals(scheme)) {
      return parseUnixScheme(target);
    }

    if ("directaddress".equals(scheme)) {
      return null;
    }

    // Unknown scheme with "://" — use full target string as address, no port
    return new ParsedTarget(target, null);
  }

  /**
   * Parses an HTTP/2 authority of the form {@code host}, {@code host:port}, or {@code [ipv6]:port}
   * into address and port. Returns {@code null} for {@code null}/empty input.
   */
  @Nullable
  public static ParsedTarget parseAuthority(@Nullable String authority) {
    if (authority == null || authority.isEmpty()) {
      return null;
    }
    return parseHostPort(authority);
  }

  @Nullable
  private static ParsedTarget parseSingleColonScheme(String scheme, String target) {
    if ("dns".equals(scheme)) {
      return parseDnsScheme(target);
    }

    if ("unix".equals(scheme) || "unix-abstract".equals(scheme)) {
      return parseUnixScheme(target);
    }

    // ipv4:, ipv6:, or other — full target as address
    return new ParsedTarget(target, null);
  }

  @Nullable
  private static ParsedTarget parseDnsScheme(String target) {
    try {
      URI uri = new URI(target);
      String endpoint = uri.isOpaque() ? uri.getSchemeSpecificPart() : uri.getPath();
      if (endpoint == null) {
        return null;
      }
      if (endpoint.startsWith("/")) {
        endpoint = endpoint.substring(1);
      }
      return parseHostPort(endpoint);
    } catch (URISyntaxException ignored) {
      String rest = target.substring("dns:".length());
      if (rest.isEmpty() || "//".equals(rest)) {
        return null;
      }
      return new ParsedTarget(target, null);
    }
  }

  @Nullable
  private static ParsedTarget parseUnixScheme(String target) {
    try {
      URI uri = new URI(target);
      String endpoint = uri.isOpaque() ? uri.getSchemeSpecificPart() : uri.getPath();
      return endpoint == null || endpoint.isEmpty() ? null : new ParsedTarget(endpoint, null);
    } catch (URISyntaxException ignored) {
      String rest = target.substring(target.indexOf(':') + 1);
      if (rest.startsWith("//")) {
        rest = rest.substring(2);
      }
      // unix://authority/path — the path (after authority) is the address
      int slashIndex = rest.indexOf('/');
      String endpoint = slashIndex != -1 ? rest.substring(slashIndex) : rest;
      return endpoint.isEmpty() ? null : new ParsedTarget(endpoint, null);
    }
  }

  @Nullable
  private static ParsedTarget parseHostPort(String hostPort) {
    if (hostPort.isEmpty()) {
      return null;
    }

    // Handle IPv6 in brackets: [::1]:8080
    if (hostPort.startsWith("[")) {
      int closeBracket = hostPort.indexOf(']');
      if (closeBracket != -1) {
        String host = hostPort.substring(1, closeBracket);
        if (host.isEmpty()) {
          return null;
        }
        if (closeBracket + 1 < hostPort.length() && hostPort.charAt(closeBracket + 1) == ':') {
          Integer port = parsePort(hostPort.substring(closeBracket + 2));
          return new ParsedTarget(host, port);
        }
        return new ParsedTarget(host, null);
      }
    }

    int lastColon = hostPort.lastIndexOf(':');
    if (lastColon == -1) {
      return new ParsedTarget(hostPort, null);
    }

    // Multiple colons — likely bare IPv6, use as-is
    int firstColon = hostPort.indexOf(':');
    if (firstColon != lastColon) {
      return new ParsedTarget(hostPort, null);
    }

    String host = hostPort.substring(0, lastColon);
    if (host.isEmpty()) {
      return null;
    }
    Integer port = parsePort(hostPort.substring(lastColon + 1));
    return new ParsedTarget(host, port);
  }

  @Nullable
  private static Integer parsePort(String portStr) {
    try {
      int port = Integer.parseInt(portStr);
      if (port >= 0 && port <= 65535) {
        return port;
      }
    } catch (NumberFormatException ignored) {
      // ignore
    }
    return null;
  }

  private static boolean isKnownScheme(String scheme) {
    return "dns".equals(scheme)
        || "unix".equals(scheme)
        || "unix-abstract".equals(scheme)
        || "ipv4".equals(scheme)
        || "ipv6".equals(scheme)
        || "xds".equals(scheme);
  }

  private static boolean isValidScheme(String scheme) {
    if (scheme.isEmpty() || !isAsciiLetter(scheme.charAt(0))) {
      return false;
    }
    for (int i = 1; i < scheme.length(); i++) {
      char c = scheme.charAt(i);
      if (!isAsciiLetter(c) && (c < '0' || c > '9') && c != '+' && c != '-' && c != '.') {
        return false;
      }
    }
    return true;
  }

  private static boolean isAsciiLetter(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
  }

  private static ResolverSelection getResolverSelection(String scheme) {
    if (getDefaultRegistryMethod == null
        || getDefaultSchemeMethod == null
        || getProviderForSchemeMethod == null) {
      return new ResolverSelection(false, "dns");
    }
    try {
      Object registry = getDefaultRegistryMethod.invoke(null);
      boolean hasProvider = getProviderForSchemeMethod.invoke(registry, scheme) != null;
      String defaultScheme = (String) getDefaultSchemeMethod.invoke(registry);
      return new ResolverSelection(hasProvider, defaultScheme.toLowerCase(Locale.ROOT));
    } catch (IllegalAccessException | InvocationTargetException e) {
      logger.log(FINE, "Failed to get gRPC resolver selection", e);
      return new ResolverSelection(false, "dns");
    }
  }

  private GrpcTargetParser() {}

  private static final class ResolverSelection {
    private final boolean hasProvider;
    private final String defaultScheme;

    private ResolverSelection(boolean hasProvider, String defaultScheme) {
      this.hasProvider = hasProvider;
      this.defaultScheme = defaultScheme;
    }
  }
}
