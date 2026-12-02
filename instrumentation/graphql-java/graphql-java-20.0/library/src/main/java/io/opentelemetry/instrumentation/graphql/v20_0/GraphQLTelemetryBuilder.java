/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.graphql.v20_0;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.api.OpenTelemetry;

/** A builder of {@link GraphQLTelemetry}. */
@SuppressWarnings({"AbbreviationAsWordInName", "MemberName"})
public final class GraphQLTelemetryBuilder {

  private final OpenTelemetry openTelemetry;

  private boolean captureDocument = false;
  private boolean sanitizeQuery = true;
  private boolean dataFetcherInstrumentationEnabled = false;
  private boolean trivialDataFetcherInstrumentationEnabled = false;
  private boolean addOperationNameToSpanName = false;

  GraphQLTelemetryBuilder(OpenTelemetry openTelemetry) {
    this.openTelemetry = openTelemetry;
  }

  /**
   * Sets whether the document should be captured in the {@code graphql.document} span attribute.
   * Default is {@code false}. Captured documents are sanitized by default; see {@link
   * #setQuerySanitizationEnabled(boolean)}.
   */
  @CanIgnoreReturnValue
  public GraphQLTelemetryBuilder setCaptureDocument(boolean captureDocument) {
    this.captureDocument = captureDocument;
    return this;
  }

  /** Sets whether sensitive information should be removed from queries. Default is {@code true}. */
  @CanIgnoreReturnValue
  public GraphQLTelemetryBuilder setQuerySanitizationEnabled(boolean sanitizeQuery) {
    this.sanitizeQuery = sanitizeQuery;
    return this;
  }

  /** Sets whether spans are created for GraphQL Data Fetchers. Default is {@code false}. */
  @CanIgnoreReturnValue
  public GraphQLTelemetryBuilder setDataFetcherInstrumentationEnabled(
      boolean dataFetcherInstrumentationEnabled) {
    this.dataFetcherInstrumentationEnabled = dataFetcherInstrumentationEnabled;
    return this;
  }

  /**
   * Sets whether spans are created for trivial GraphQL Data Fetchers. A trivial DataFetcher is one
   * that simply maps data from an object to a field. Default is {@code false}.
   */
  @CanIgnoreReturnValue
  public GraphQLTelemetryBuilder setTrivialDataFetcherInstrumentationEnabled(
      boolean trivialDataFetcherInstrumentationEnabled) {
    this.trivialDataFetcherInstrumentationEnabled = trivialDataFetcherInstrumentationEnabled;
    return this;
  }

  /**
   * Sets whether GraphQL operation name is added to the span name. Default is {@code false}.
   *
   * <p>WARNING: GraphQL operation name is provided by the client and can have high cardinality. Use
   * only when the server is not exposed to malicious clients.
   */
  @CanIgnoreReturnValue
  public GraphQLTelemetryBuilder setOperationNameInSpanNameEnabled(
      boolean addOperationNameToSpanName) {
    this.addOperationNameToSpanName = addOperationNameToSpanName;
    return this;
  }

  /**
   * Returns a new {@link GraphQLTelemetry} with the settings of this {@link
   * GraphQLTelemetryBuilder}.
   */
  public GraphQLTelemetry build() {
    return new GraphQLTelemetry(
        openTelemetry,
        captureDocument,
        sanitizeQuery,
        GraphqlInstrumenterFactory.createDataFetcherInstrumenter(
            openTelemetry, dataFetcherInstrumentationEnabled),
        trivialDataFetcherInstrumentationEnabled,
        addOperationNameToSpanName);
  }
}
