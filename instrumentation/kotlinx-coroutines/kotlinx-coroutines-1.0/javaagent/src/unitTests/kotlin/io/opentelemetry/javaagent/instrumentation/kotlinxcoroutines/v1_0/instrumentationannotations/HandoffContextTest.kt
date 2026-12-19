/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kotlinxcoroutines.v1_0.instrumentationannotations

import io.opentelemetry.context.Context
import io.opentelemetry.context.ContextKey
import io.opentelemetry.context.ImplicitContextKeyed
import io.opentelemetry.context.Scope
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class HandoffContextTest {

  companion object {
    private val KEY = ContextKey.named<String>("key")
  }

  @Test
  fun `making the context current opens a handoff until the scope closes`() {
    assertThat(currentScopeHandoff()).isNull()

    val scope = HandoffContext(Context.root()).makeCurrent()
    assertThat(currentScopeHandoff()).isNotNull()

    scope.close()
    assertThat(currentScopeHandoff()).isNull()
  }

  @Test
  fun `the wrapped context is the one made current`() {
    val delegate = Context.root().with(KEY, "value")

    HandoffContext(delegate).makeCurrent().use {
      assertThat(Context.current()).isSameAs(delegate)
    }
    assertThat(Context.current()).isSameAs(Context.root())
  }

  @Test
  fun `a derived context keeps the handoff`() {
    val derived = HandoffContext(Context.root()).with(KEY, "value")

    assertThat(derived).isInstanceOf(HandoffContext::class.java)
    assertThat(derived.get(KEY)).isEqualTo("value")
    derived.makeCurrent().use {
      assertThat(currentScopeHandoff()).isNotNull()
    }
    assertThat(currentScopeHandoff()).isNull()
  }

  @Test
  fun `a context derived with an implicit key keeps the handoff`() {
    val derived = HandoffContext(Context.root()).with(ImplicitKeyed("value"))

    assertThat(derived).isInstanceOf(HandoffContext::class.java)
    assertThat(derived.get(KEY)).isEqualTo("value")
  }

  @Test
  fun `deferred scopes close most recent first while the span context is still current`() {
    val span = Context.root().with(KEY, "span")
    val closed = mutableListOf<Pair<String, Context>>()
    val scope = HandoffContext(span).makeCurrent()
    val handoff = currentScopeHandoff()!!
    handoff.defer(Scope { closed.add("first" to Context.current()) })
    handoff.defer(Scope { closed.add("second" to Context.current()) })

    scope.close()

    assertThat(closed.map { it.first }).containsExactly("second", "first")
    assertThat(closed.map { it.second }).containsOnly(span)
    assertThat(Context.current()).isSameAs(Context.root())
  }

  @Test
  fun `a scope the runtime already closed is no longer deferred`() {
    val deferred = Scope {}
    val scope = HandoffContext(Context.root()).makeCurrent()
    val handoff = currentScopeHandoff()!!
    handoff.defer(deferred)

    assertThat(handoff.undefer(deferred)).isTrue()
    assertThat(handoff.undefer(deferred)).isFalse()

    scope.close()
  }

  @Test
  fun `closing the scope twice closes the deferred scopes once`() {
    var closed = 0
    val scope = HandoffContext(Context.root()).makeCurrent()
    currentScopeHandoff()!!.defer(Scope { closed++ })

    scope.close()
    scope.close()

    assertThat(closed).isEqualTo(1)
  }

  @Test
  fun `nested handoffs restore the enclosing one`() {
    val outer = HandoffContext(Context.root()).makeCurrent()
    val outerHandoff = currentScopeHandoff()

    val inner = HandoffContext(Context.root()).makeCurrent()
    assertThat(currentScopeHandoff()).isNotSameAs(outerHandoff)

    inner.close()
    assertThat(currentScopeHandoff()).isSameAs(outerHandoff)

    outer.close()
    assertThat(currentScopeHandoff()).isNull()
  }

  private class ImplicitKeyed(private val value: String) : ImplicitContextKeyed {
    override fun storeInContext(context: Context): Context = context.with(KEY, value)
  }
}
