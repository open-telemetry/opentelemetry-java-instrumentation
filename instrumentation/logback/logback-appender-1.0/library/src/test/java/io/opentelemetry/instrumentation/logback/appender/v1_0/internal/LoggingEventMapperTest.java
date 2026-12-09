/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.appender.v1_0.internal;

import static io.opentelemetry.api.common.AttributeKey.booleanArrayKey;
import static io.opentelemetry.api.common.AttributeKey.doubleArrayKey;
import static io.opentelemetry.api.common.AttributeKey.longArrayKey;
import static io.opentelemetry.api.common.AttributeKey.stringArrayKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.semconv.incubating.UserIncubatingAttributes.USER_NAME;
import static java.util.Arrays.asList;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.api.logs.LogRecordBuilder;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.api.logs.LoggerBuilder;
import io.opentelemetry.api.logs.LoggerProvider;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;

@DisabledInNativeImage // conflict with Mockito
class LoggingEventMapperTest {

  @Test
  void testDefault() {
    // given
    LoggingEventMapper mapper = LoggingEventMapper.builder().build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("key1", "value1");
    contextData.put("key2", "value2");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    // when
    mapper.captureMdcAttributes(builder, contextData);

    // then
    verifyNoInteractions(builder);
  }

  @Test
  void defaultMdcReaderUsesLoggingEventGetter() {
    ILoggingEvent event = mock(ILoggingEvent.class);
    when(event.getLoggerName()).thenReturn("test");
    when(event.getMDCPropertyMap()).thenReturn(singletonMap("key", "value"));

    LoggerProvider loggerProvider = mock(LoggerProvider.class);
    LoggerBuilder loggerBuilder = mock(LoggerBuilder.class);
    Logger logger = mock(Logger.class);
    LogRecordBuilder recordBuilder = mock(LogRecordBuilder.class);
    when(loggerProvider.loggerBuilder(anyString())).thenReturn(loggerBuilder);
    when(loggerBuilder.build()).thenReturn(logger);
    when(logger.logRecordBuilder()).thenReturn(recordBuilder);

    LoggingEventMapper mapper =
        LoggingEventMapper.builder().setMdcAttributes(include("key")).build();
    mapper.emit(loggerProvider, event, -1);

    verify(event).getMDCPropertyMap();
    verify(recordBuilder).setAttribute(stringKey("key"), "value");
    verify(recordBuilder).emit();
  }

  @Test
  void emptyLoggerContextSelectorDoesNotReadContext() {
    ILoggingEvent event = mock(ILoggingEvent.class);
    when(event.getLoggerName()).thenReturn("test");
    when(event.getMDCPropertyMap()).thenReturn(singletonMap("key", "value"));

    LoggerProvider loggerProvider = mock(LoggerProvider.class);
    LoggerBuilder loggerBuilder = mock(LoggerBuilder.class);
    Logger logger = mock(Logger.class);
    when(loggerProvider.loggerBuilder(anyString())).thenReturn(loggerBuilder);
    when(loggerBuilder.build()).thenReturn(logger);
    when(logger.logRecordBuilder()).thenReturn(mock(LogRecordBuilder.class));

    LoggingEventMapper.builder()
        .setLoggerContextAttributes(IncludeExclude.builder().build())
        .build()
        .emit(loggerProvider, event, -1);

    verify(event, never()).getLoggerContextVO();
  }

  @Test
  void testSome() {
    // given
    LoggingEventMapper mapper =
        LoggingEventMapper.builder().setMdcAttributes(include("key2")).build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("key1", "value1");
    contextData.put("key2", "value2");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    // when
    mapper.captureMdcAttributes(builder, contextData);

    // then
    verify(builder).setAttribute(stringKey("key2"), "value2");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testAll() {
    // given
    LoggingEventMapper mapper = LoggingEventMapper.builder().setMdcAttributes(include("*")).build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("key1", "value1");
    contextData.put("key2", "value2");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    // when
    mapper.captureMdcAttributes(builder, contextData);

    // then
    verify(builder).setAttribute(stringKey("key1"), "value1");
    verify(builder).setAttribute(stringKey("key2"), "value2");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testWildcardPatterns() {
    LoggingEventMapper mapper =
        LoggingEventMapper.builder().setMdcAttributes(include("request-?d", "user.*")).build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("request-id", "123");
    contextData.put("request-name", "ignored");
    contextData.put("user.name", "alice");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    mapper.captureMdcAttributes(builder, contextData);

    verify(builder).setAttribute(stringKey("request-id"), "123");
    verify(builder).setAttribute(USER_NAME, "alice");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testExcludeOnly() {
    LoggingEventMapper mapper =
        LoggingEventMapper.builder()
            .setMdcAttributes(
                IncludeExclude.builder().setExcluded(singletonList("*secret*")).build())
            .build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("request-id", "123");
    contextData.put("client-secret", "ignored");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    mapper.captureMdcAttributes(builder, contextData);

    verify(builder).setAttribute(stringKey("request-id"), "123");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testExclusionsTakePrecedence() {
    LoggingEventMapper mapper =
        LoggingEventMapper.builder()
            .setMdcAttributes(
                IncludeExclude.builder()
                    .setIncluded(singletonList("request-*"))
                    .setExcluded(singletonList("*-secret"))
                    .build())
            .build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("request-id", "123");
    contextData.put("request-secret", "ignored");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    mapper.captureMdcAttributes(builder, contextData);

    verify(builder).setAttribute(stringKey("request-id"), "123");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testEmptySelectorCapturesNothing() {
    LoggingEventMapper mapper =
        LoggingEventMapper.builder().setMdcAttributes(IncludeExclude.builder().build()).build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("key1", "value1");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    mapper.captureMdcAttributes(builder, contextData);

    verifyNoInteractions(builder);
  }

  @Test
  void testEventNameMdc() {
    // given
    LoggingEventMapper mapper =
        LoggingEventMapper.builder().setMdcAttributes(include("key1")).build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("key1", "value1");
    contextData.put("otel.event.name", "MyEventName");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    // when
    mapper.captureMdcAttributes(builder, contextData);

    // then
    verify(builder).setAttribute(stringKey("key1"), "value1");
    verify(builder).setEventName("MyEventName");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testEventNameMdcWithCaptureAll() {
    // given
    LoggingEventMapper mapper = LoggingEventMapper.builder().setMdcAttributes(include("*")).build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("key1", "value1");
    contextData.put("otel.event.name", "MyEventName");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    // when
    mapper.captureMdcAttributes(builder, contextData);

    // then
    verify(builder).setAttribute(stringKey("key1"), "value1");
    verify(builder).setEventName("MyEventName");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testEventNameMdcWithoutMdcCapture() {
    // given
    LoggingEventMapper mapper = LoggingEventMapper.builder().build();
    Map<String, String> contextData = new HashMap<>();
    contextData.put("otel.event.name", "MyEventName");
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    // when
    mapper.captureMdcAttributes(builder, contextData);

    // then
    verify(builder).setEventName("MyEventName");
    verifyNoMoreInteractions(builder);
  }

  @Test
  void testCaptureAttributeArray() {
    LogRecordBuilder builder = mock(LogRecordBuilder.class);

    LoggingEventMapper.captureAttribute(builder, "booleanArray", new boolean[] {true});
    LoggingEventMapper.captureAttribute(builder, "BooleanArray", new Boolean[] {true});

    LoggingEventMapper.captureAttribute(builder, "byteArray", new byte[] {2});
    LoggingEventMapper.captureAttribute(builder, "ByteArray", new Byte[] {2});

    LoggingEventMapper.captureAttribute(builder, "shortArray", new short[] {2});
    LoggingEventMapper.captureAttribute(builder, "ShortArray", new Short[] {2});

    LoggingEventMapper.captureAttribute(builder, "intArray", new int[] {2});
    LoggingEventMapper.captureAttribute(builder, "IntegerArray", new Integer[] {2});

    LoggingEventMapper.captureAttribute(builder, "longArray", new long[] {2});
    LoggingEventMapper.captureAttribute(builder, "LongArray", new Long[] {2L});

    LoggingEventMapper.captureAttribute(builder, "floatArray", new float[] {2.0f});
    LoggingEventMapper.captureAttribute(builder, "FloatArray", new Float[] {2.0f});

    LoggingEventMapper.captureAttribute(builder, "doubleArray", new double[] {2.0});
    LoggingEventMapper.captureAttribute(builder, "DoubleArray", new Double[] {2.0});

    LoggingEventMapper.captureAttribute(builder, "ObjectArray", new Object[] {"test"});
    LoggingEventMapper.captureAttribute(builder, "List", singletonList("test"));
    LoggingEventMapper.captureAttribute(builder, "Set", singleton("test"));

    verify(builder).setAttribute(booleanArrayKey("booleanArray"), singletonList(true));
    verify(builder).setAttribute(booleanArrayKey("BooleanArray"), singletonList(true));
    verify(builder).setAttribute(longArrayKey("byteArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("ByteArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("shortArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("ShortArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("intArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("IntegerArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("longArray"), singletonList(2L));
    verify(builder).setAttribute(longArrayKey("LongArray"), singletonList(2L));
    verify(builder).setAttribute(doubleArrayKey("floatArray"), singletonList(2.0));
    verify(builder).setAttribute(doubleArrayKey("FloatArray"), singletonList(2.0));
    verify(builder).setAttribute(doubleArrayKey("doubleArray"), singletonList(2.0));
    verify(builder).setAttribute(doubleArrayKey("DoubleArray"), singletonList(2.0));
    verify(builder).setAttribute(stringArrayKey("ObjectArray"), singletonList("test"));
    verify(builder).setAttribute(stringArrayKey("List"), singletonList("test"));
    verify(builder).setAttribute(stringArrayKey("Set"), singletonList("test"));
    verifyNoMoreInteractions(builder);
  }

  private static IncludeExclude include(String... patterns) {
    return IncludeExclude.builder().setIncluded(asList(patterns)).build();
  }
}
