/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.ktor.common.v2_0

import io.ktor.http.*
import io.ktor.server.plugins.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerAttributesGetter
import io.opentelemetry.instrumentation.ktor.common.v2_0.internal.isIpAddress
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.logging.Level.FINE
import java.util.logging.Logger

internal object KtorHttpServerAttributesGetter : HttpServerAttributesGetter<ApplicationRequest, ApplicationResponse> {

  private val logger = Logger.getLogger(KtorHttpServerAttributesGetter::class.java.name)

  private val GET_REMOTE_ADDRESS_METHOD_HANDLE: MethodHandle? = getRemoteAddressMethodHandle()

  private fun getRemoteAddressMethodHandle(): MethodHandle? = try {
    MethodHandles.lookup().findVirtual(RequestConnectionPoint::class.java, "getRemoteAddress", MethodType.methodType(String::class.java))
  } catch (ignored: Exception) {
    null
  }

  override fun getHttpRequestMethod(request: ApplicationRequest): String = request.httpMethod.value

  override fun getHttpRequestHeader(request: ApplicationRequest, name: String): List<String> = request.headers.getAll(name) ?: emptyList()

  override fun getHttpRequestHeaderNames(request: ApplicationRequest): Collection<String> = request.headers.names()

  override fun getHttpResponseStatusCode(request: ApplicationRequest, response: ApplicationResponse, error: Throwable?): Int? = response.status()?.value

  override fun getHttpResponseHeader(request: ApplicationRequest, response: ApplicationResponse, name: String): List<String> = response.headers.allValues().getAll(name) ?: emptyList()

  override fun getHttpResponseHeaderNames(request: ApplicationRequest, response: ApplicationResponse): Collection<String> = response.headers.allValues().names()

  override fun getUrlScheme(request: ApplicationRequest): String = request.origin.scheme

  override fun getUrlPath(request: ApplicationRequest): String = request.path()

  override fun getUrlQuery(request: ApplicationRequest): String? {
    val uri = request.origin.uri
    val queryStart = uri.indexOf('?')
    return if (queryStart < 0) null else uri.substring(queryStart + 1)
  }

  override fun getNetworkProtocolName(request: ApplicationRequest, response: ApplicationResponse?): String? = if (request.httpVersion.startsWith("HTTP/")) "http" else null

  override fun getNetworkProtocolVersion(request: ApplicationRequest, response: ApplicationResponse?): String? = if (request.httpVersion.startsWith("HTTP/")) request.httpVersion.substring("HTTP/".length) else null

  override fun getNetworkPeerAddress(request: ApplicationRequest, response: ApplicationResponse?): String? {
    if (GET_REMOTE_ADDRESS_METHOD_HANDLE == null) {
      return null
    }

    val remote = try {
      GET_REMOTE_ADDRESS_METHOD_HANDLE.invoke(request.local) as String
    } catch (t: Throwable) {
      logger.log(FINE, "Failed to get Ktor remote address", t)
      "unknown"
    }
    if ("unknown" != remote && isIpAddress(remote)) {
      return remote
    }
    return null
  }
}
