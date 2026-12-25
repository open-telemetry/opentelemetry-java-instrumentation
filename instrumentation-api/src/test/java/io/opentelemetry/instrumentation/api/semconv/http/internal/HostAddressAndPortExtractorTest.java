/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http.internal;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.api.semconv.http.HttpCommonAttributesGetter;
import io.opentelemetry.instrumentation.api.semconv.network.internal.AddressAndPortExtractor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HostAddressAndPortExtractorTest {

  private static final String REQUEST = "request";

  @Mock HttpCommonAttributesGetter<String, String> getter;
  @Mock AddressAndPortExtractor.AddressPortSink sink;

  @InjectMocks HostAddressAndPortExtractor<String> underTest;

  @Test
  void noHostHeader() {
    when(getter.getHttpRequestHeader(REQUEST, "host")).thenReturn(emptyList());

    underTest.extract(sink, REQUEST);

    verifyNoInteractions(sink);
  }

  @ParameterizedTest
  @CsvSource({"host, host", "host:port, host", "[2001:db8::1], 2001:db8::1"})
  void extractsAddressOnly(String hostHeader, String expectedAddress) {
    when(getter.getHttpRequestHeader(REQUEST, "host")).thenReturn(singletonList(hostHeader));

    underTest.extract(sink, REQUEST);

    verify(sink).setAddress(expectedAddress);
    verifyNoMoreInteractions(sink);
  }

  @ParameterizedTest
  @CsvSource({"host:42, host, 42", "[2001:db8::1]:42, 2001:db8::1, 42"})
  void extractsAddressAndPort(String hostHeader, String expectedAddress, int expectedPort) {
    when(getter.getHttpRequestHeader(REQUEST, "host")).thenReturn(singletonList(hostHeader));

    underTest.extract(sink, REQUEST);

    verify(sink).setAddress(expectedAddress);
    verify(sink).setPort(expectedPort);
    verifyNoMoreInteractions(sink);
  }
}
