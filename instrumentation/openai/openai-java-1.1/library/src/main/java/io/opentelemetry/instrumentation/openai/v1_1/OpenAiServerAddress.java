/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.core.ClientOptions;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.UrlParser;
import java.lang.reflect.Field;
import javax.annotation.Nullable;

/** The host and port of the base URL that an OpenAI client sends its requests to. */
final class OpenAiServerAddress {

  static final OpenAiServerAddress EMPTY = new OpenAiServerAddress(null, null);

  // the SDK has no public getter for the options of a built client or service, but its client and
  // service implementations keep them in a private clientOptions field
  private static final ClassValue<ClientOptionsAccessor> clientOptionsAccessors =
      new ClassValue<ClientOptionsAccessor>() {
        @Override
        protected ClientOptionsAccessor computeValue(Class<?> type) {
          return ClientOptionsAccessor.create(type);
        }
      };

  @Nullable private final String address;
  @Nullable private final Integer port;

  /**
   * Returns the server address that an SDK client or service sends to, or {@link #EMPTY} if its
   * options can't be read.
   */
  static OpenAiServerAddress create(Object clientOrService) {
    ClientOptions clientOptions =
        clientOptionsAccessors.get(clientOrService.getClass()).get(clientOrService);
    if (clientOptions == null) {
      return EMPTY;
    }
    return parse(clientOptions.baseUrl());
  }

  // visible for testing
  static OpenAiServerAddress parse(String baseUrl) {
    String url = withoutUserInfo(baseUrl);
    String host = UrlParser.getHost(url);
    if (host == null) {
      return EMPTY;
    }
    Integer port = UrlParser.getPort(url);
    if (port == null) {
      port = defaultPort(url);
    }
    return new OpenAiServerAddress(host, port);
  }

  private OpenAiServerAddress(@Nullable String address, @Nullable Integer port) {
    this.address = address;
    this.port = port;
  }

  @Nullable
  String getAddress() {
    return address;
  }

  @Nullable
  Integer getPort() {
    return port;
  }

  // UrlParser reads user info as the host and port, so drop it to keep credentials out of the
  // attributes
  private static String withoutUserInfo(String url) {
    int schemeEndIndex = url.indexOf(':');
    if (schemeEndIndex == -1 || !url.startsWith("//", schemeEndIndex + 1)) {
      return url;
    }
    int authorityStartIndex = schemeEndIndex + 3;
    int authorityEndIndex = authorityStartIndex;
    while (authorityEndIndex < url.length() && "/?#".indexOf(url.charAt(authorityEndIndex)) == -1) {
      authorityEndIndex++;
    }
    int userInfoEndIndex = url.lastIndexOf('@', authorityEndIndex - 1);
    if (userInfoEndIndex < authorityStartIndex) {
      return url;
    }
    return url.substring(0, authorityStartIndex) + url.substring(userInfoEndIndex + 1);
  }

  @Nullable
  private static Integer defaultPort(String url) {
    if (url.regionMatches(true, 0, "https:", 0, 6)) {
      return 443;
    }
    if (url.regionMatches(true, 0, "http:", 0, 5)) {
      return 80;
    }
    return null;
  }

  private static final class ClientOptionsAccessor {
    private static final ClientOptionsAccessor UNAVAILABLE = new ClientOptionsAccessor(null);

    @Nullable private final Field field;

    private ClientOptionsAccessor(@Nullable Field field) {
      this.field = field;
    }

    private static ClientOptionsAccessor create(Class<?> type) {
      try {
        Field field = type.getDeclaredField("clientOptions");
        if (field.getType() != ClientOptions.class) {
          return UNAVAILABLE;
        }
        field.setAccessible(true);
        return new ClientOptionsAccessor(field);
      } catch (Exception ignored) {
        return UNAVAILABLE;
      }
    }

    @Nullable
    private ClientOptions get(Object clientOrService) {
      if (field == null) {
        return null;
      }
      try {
        return (ClientOptions) field.get(clientOrService);
      } catch (Exception ignored) {
        return null;
      }
    }
  }
}
