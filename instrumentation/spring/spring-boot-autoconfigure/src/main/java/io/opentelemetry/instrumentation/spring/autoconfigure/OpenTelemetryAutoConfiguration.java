/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure;

import org.springframework.context.annotation.Import;

/**
 * @deprecated Use {@link
 *     io.opentelemetry.instrumentation.spring.boot.autoconfigure.OpenTelemetryAutoConfiguration}
 *     instead. May be removed in the next major release.
 */
@Deprecated
@Import(
    io.opentelemetry.instrumentation.spring.boot.autoconfigure.OpenTelemetryAutoConfiguration.class)
public class OpenTelemetryAutoConfiguration {}
