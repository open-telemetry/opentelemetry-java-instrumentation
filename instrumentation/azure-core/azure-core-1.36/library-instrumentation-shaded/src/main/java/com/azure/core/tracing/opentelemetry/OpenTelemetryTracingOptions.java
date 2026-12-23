/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.azure.core.tracing.opentelemetry;

import com.azure.core.util.TracingOptions;

/**
 * Stub for the unused Azure tracing options in the shaded jar. The upstream implementation calls a
 * {@link TracingOptions} constructor unavailable in Azure Core 1.36.0.
 */
@SuppressWarnings("ClasspathShadowing")
public class OpenTelemetryTracingOptions extends TracingOptions {}
