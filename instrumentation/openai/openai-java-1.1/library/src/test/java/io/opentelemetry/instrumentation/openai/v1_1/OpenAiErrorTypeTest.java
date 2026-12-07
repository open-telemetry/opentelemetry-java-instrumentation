/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static org.assertj.core.api.Assertions.assertThat;

import com.openai.core.JsonField;
import com.openai.core.JsonValue;
import com.openai.core.http.Headers;
import com.openai.errors.BadRequestException;
import com.openai.models.ErrorObject;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OpenAiErrorTypeTest {

  @Test
  void nullError() {
    assertThat(OpenAiErrorType.getErrorType(null)).isNull();
  }

  @Test
  void ordinaryException() {
    Throwable error = new IllegalStateException();

    assertThat(OpenAiErrorType.getErrorType(error))
        .isEqualTo(IllegalStateException.class.getName());
  }

  @Test
  void serviceErrorCode() {
    Throwable error = serviceException(Optional.of(" provider_code "), false);

    assertThat(OpenAiErrorType.getErrorType(error)).isEqualTo(" provider_code ");
  }

  @Test
  void missingServiceErrorCode() {
    Throwable error = serviceException(Optional.empty(), false);

    assertThat(OpenAiErrorType.getErrorType(error)).isEqualTo(BadRequestException.class.getName());
  }

  @Test
  void malformedServiceErrorCode() {
    Throwable error = serviceException(Optional.empty(), true);

    assertThat(OpenAiErrorType.getErrorType(error)).isEqualTo(BadRequestException.class.getName());
  }

  private static BadRequestException serviceException(
      Optional<String> code, boolean malformedCode) {
    ErrorObject.Builder error =
        ErrorObject.builder().message("test error").param(Optional.empty()).type("invalid_request");
    if (malformedCode) {
      error.code(malformedCode());
    } else {
      error.code(code);
    }
    return BadRequestException.builder()
        .headers(Headers.builder().build())
        .error(error.build())
        .build();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static JsonField<String> malformedCode() {
    return (JsonField) JsonValue.from(42);
  }
}
