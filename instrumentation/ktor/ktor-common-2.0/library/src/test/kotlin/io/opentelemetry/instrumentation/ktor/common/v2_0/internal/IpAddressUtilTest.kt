/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.ktor.common.v2_0.internal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class IpAddressUtilTest {

  @ParameterizedTest
  @CsvSource(
    "2001:0660:7401:0200:0000:0000:0edf:bdd7, true",
    "2001:0660:7401:0200:0000:0000:0edf:bdd7:33, false",
    "127.0.0.1, true",
    "127.0.0.1.1, false",
    "localhost, false",
  )
  fun `test ip address`(address: String, expected: Boolean) {
    assertThat(isIpAddress(address)).isEqualTo(expected)
  }
}
