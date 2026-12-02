/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hibernate.v3_3;

import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.trace.SpanKind;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.hibernate.Query;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class QueryTest extends AbstractHibernateTest {

  @Test
  void testHibernateQueryUpdate() {
    testing.runWithSpan(
        "parent",
        () -> {
          Session session = sessionFactory.openSession();
          session.beginTransaction();
          Query query =
              session.createQuery(
                  "update io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value set name = ?");
          query.setParameter(0, "alyx");
          query.executeUpdate();
          session.getTransaction().commit();
          session.close();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                assertSessionSpan(
                    span,
                    trace.getSpan(0),
                    "update io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value"),
            span -> assertClientSpan(span, trace.getSpan(1)),
            span ->
                assertSpanWithSessionId(
                    span, trace.getSpan(0), "Transaction.commit", trace.getSpan(1))));
  }

  @ParameterizedTest
  @MethodSource("readQueries")
  void testHibernateQueryRead(Consumer<Session> queryInteraction) {
    testing.runWithSpan(
        "parent2",
        () -> {
          Session session = sessionFactory.openSession();
          queryInteraction.accept(session);
          session.close();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent2").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                assertSessionSpan(
                    span,
                    trace.getSpan(0),
                    "select io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value"),
            span -> assertClientSpan(span, trace.getSpan(1), "select")));
  }

  private static Stream<Arguments> readQueries() {
    return Stream.of(
        argumentSet(
            "Query.list",
            (Consumer<Session>)
                sess -> {
                  Query q =
                      sess.createQuery(
                          "from io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value where id = ?");
                  q.setParameter(0, 1L);
                  q.list();
                }),
        argumentSet(
            "Query.uniqueResult",
            (Consumer<Session>)
                sess -> {
                  Query q =
                      sess.createQuery(
                          "from io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value where id = ?");
                  q.setParameter(0, 1L);
                  q.uniqueResult();
                }),
        argumentSet(
            "Query.iterate",
            (Consumer<Session>)
                sess -> {
                  Query q =
                      sess.createQuery(
                          "from io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value");
                  q.iterate();
                }),
        argumentSet(
            "Query.scroll",
            (Consumer<Session>)
                sess -> {
                  Query q =
                      sess.createQuery(
                          "from io.opentelemetry.javaagent.instrumentation.hibernate.v3_3.Value");
                  q.scroll();
                }));
  }
}
