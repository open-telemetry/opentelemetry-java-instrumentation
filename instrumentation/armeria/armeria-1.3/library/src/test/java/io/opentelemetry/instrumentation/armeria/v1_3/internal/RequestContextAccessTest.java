/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.armeria.v1_3.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.linecorp.armeria.common.RequestContext;
import java.net.SocketAddress;
import org.junit.jupiter.api.Test;

class RequestContextAccessTest {

  @Test
  @SuppressWarnings(
      "MockitoDoSetup") // Armeria 1.24+ narrows the return types to InetSocketAddress.
  void preservesLocalAndRemoteAddresses() throws NoSuchMethodException {
    Class<? extends SocketAddress> addressType =
        RequestContext.class
            .getMethod("remoteAddress")
            .getReturnType()
            .asSubclass(SocketAddress.class);
    SocketAddress local = mock(addressType);
    SocketAddress peer = mock(addressType);
    RequestContext context = mock(RequestContext.class);
    doReturn(local).when(context).localAddress();
    doReturn(peer).when(context).remoteAddress();

    assertThat(RequestContextAccess.localAddress(context)).isSameAs(local);
    assertThat(RequestContextAccess.remoteAddress(context)).isSameAs(peer);
  }

  @Test
  void omitsAddressesWhenAccessorsFail() {
    RequestContext context = mock(RequestContext.class);
    when(context.localAddress()).thenThrow(new IllegalStateException("local address failed"));
    when(context.remoteAddress()).thenThrow(new IllegalStateException("remote address failed"));

    assertThat(RequestContextAccess.localAddress(context)).isNull();
    assertThat(RequestContextAccess.remoteAddress(context)).isNull();
  }
}
