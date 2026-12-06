/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.mdc.v1_0.internal;

import static java.util.Collections.emptyMap;

import java.io.Serializable;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class MdcContext extends AbstractMap<String, String> implements Serializable {
  private static final long serialVersionUID = 1L;

  private final Map<String, String> enrichedMdc;
  private final Map<String, String> applicationMdc;

  public MdcContext(@Nullable Map<String, String> mdc) {
    enrichedMdc = new HashMap<>(mdc == null ? emptyMap() : mdc);
    applicationMdc = new HashMap<>(mdc == null ? emptyMap() : getApplicationMdc(mdc));
  }

  public static Map<String, String> getApplicationMdc(Map<String, String> mdc) {
    return mdc instanceof MdcContext ? ((MdcContext) mdc).applicationMdc : mdc;
  }

  public void putEnrichment(String key, String value) {
    enrichedMdc.put(key, value);
  }

  @Override
  public int size() {
    return enrichedMdc.size();
  }

  @Override
  public boolean containsKey(Object key) {
    return enrichedMdc.containsKey(key);
  }

  @Override
  public String get(Object key) {
    return enrichedMdc.get(key);
  }

  @Override
  public String put(String key, String value) {
    applicationMdc.put(key, value);
    return enrichedMdc.put(key, value);
  }

  @Override
  public String remove(Object key) {
    applicationMdc.remove(key);
    return enrichedMdc.remove(key);
  }

  @Override
  public void clear() {
    applicationMdc.clear();
    enrichedMdc.clear();
  }

  @Override
  public Set<Entry<String, String>> entrySet() {
    return new AbstractSet<Entry<String, String>>() {
      @Override
      public int size() {
        return enrichedMdc.size();
      }

      @Override
      public Iterator<Entry<String, String>> iterator() {
        Iterator<Entry<String, String>> iterator = enrichedMdc.entrySet().iterator();
        return new Iterator<Entry<String, String>>() {
          @Nullable private String key;

          @Override
          public boolean hasNext() {
            return iterator.hasNext();
          }

          @Override
          public Entry<String, String> next() {
            Entry<String, String> entry = iterator.next();
            key = entry.getKey();
            return new Entry<String, String>() {
              @Override
              public String getKey() {
                return entry.getKey();
              }

              @Override
              public String getValue() {
                return entry.getValue();
              }

              @Override
              public String setValue(String value) {
                applicationMdc.put(getKey(), value);
                return entry.setValue(value);
              }

              @Override
              public boolean equals(Object other) {
                return entry.equals(other);
              }

              @Override
              public int hashCode() {
                return entry.hashCode();
              }
            };
          }

          @Override
          public void remove() {
            iterator.remove();
            applicationMdc.remove(key);
          }
        };
      }
    };
  }

  private Object writeReplace() {
    // Socket appenders must not require OpenTelemetry classes on the receiving side.
    return new HashMap<>(enrichedMdc);
  }
}
