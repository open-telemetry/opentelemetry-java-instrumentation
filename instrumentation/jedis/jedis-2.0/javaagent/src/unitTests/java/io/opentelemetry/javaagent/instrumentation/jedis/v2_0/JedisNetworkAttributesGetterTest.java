/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v2_0;

import static io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisClusterCommandContext.currentCommandContext;
import static io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisPipelineContext.currentBatch;
import static io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisPipelineContext.currentTransactionFraming;
import static io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisPipelineContext.transactionFraming;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisClusterCommandInstrumentation.CommandAdvice.AdviceState;
import io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisPipelineContext.BatchState;
import io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisPipelineContext.TransactionFraming;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.Queable;
import redis.clients.jedis.Transaction;

class JedisNetworkAttributesGetterTest {

  @Test
  @EnabledForJreRange(min = JRE.JAVA_16)
  void preservesUnixPeerInPipelinesAndTransactions() throws ReflectiveOperationException {
    SocketAddress peer =
        (SocketAddress)
            Class.forName("java.net.UnixDomainSocketAddress")
                .getMethod("of", String.class)
                .invoke(null, "redis.sock");
    JedisRequest request = requestWithPeer(peer);
    request.capturePeerAddress();

    assertThat(JedisRequest.createPipeline(singletonList(request)).getPeerAddress()).isSameAs(peer);
    assertThat(JedisRequest.createTransaction(singletonList(request), null).getPeerAddress())
        .isSameAs(peer);
    JedisDbAttributesGetter getter = new JedisDbAttributesGetter();
    assertThat(getter.getNetworkPeerSocketAddress(request, null)).isSameAs(peer);
  }

  @ParameterizedTest
  @MethodSource("resolvedAddresses")
  void usesConnectedInetSocketAddress(InetAddress address) {
    InetSocketAddress peerAddress = new InetSocketAddress(address, 6379);
    Socket socket =
        new Socket() {
          @Override
          public SocketAddress getRemoteSocketAddress() {
            return peerAddress;
          }

          @Override
          public boolean isConnected() {
            return true;
          }
        };
    Connection connection =
        new Connection() {
          @Override
          public Socket getSocket() {
            return socket;
          }
        };
    JedisRequest request = request(connection, Protocol.Command.GET);
    request.capturePeerAddress();

    assertThat(request.getPeerAddress()).isEqualTo(peerAddress);
  }

  @Test
  void doesNotFormatResolvedInetAddressWhileCapturing() {
    InetAddress address = mock(InetAddress.class);
    InetSocketAddress peerAddress = new InetSocketAddress(address, 6379);
    JedisRequest request = requestWithPeer(peerAddress);

    request.capturePeerAddress();

    assertThat(request.getPeerAddress()).isSameAs(peerAddress);
    verify(address, never()).getHostAddress();
  }

  @Test
  void emitsConnectedSocketAddress() {
    InetSocketAddress peerAddress = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest request = requestWithPeer(peerAddress);
    request.capturePeerAddress();

    assertThat(new JedisDbAttributesGetter().getNetworkPeerSocketAddress(request, null))
        .isEqualTo(peerAddress);
  }

  @Test
  void dropsMissingSocketAddress() {
    JedisRequest request = request(new Connection(), Protocol.Command.GET);
    request.capturePeerAddress();

    assertThat(request.getPeerAddress()).isNull();
  }

  @Test
  void dropsUnresolvedSocketAddress() {
    InetSocketAddress peerAddress = InetSocketAddress.createUnresolved("redis.example", 6379);
    Socket socket =
        new Socket() {
          @Override
          public SocketAddress getRemoteSocketAddress() {
            return peerAddress;
          }

          @Override
          public boolean isConnected() {
            return true;
          }
        };
    Connection connection =
        new Connection() {
          @Override
          public Socket getSocket() {
            return socket;
          }
        };
    JedisRequest request = request(connection, Protocol.Command.GET);
    request.capturePeerAddress();

    assertThat(request.getPeerAddress()).isNull();
  }

  @Test
  void dropsClosedSocketAddress() {
    InetSocketAddress peerAddress = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    Socket socket =
        new Socket() {
          @Override
          public SocketAddress getRemoteSocketAddress() {
            return peerAddress;
          }

          @Override
          public boolean isConnected() {
            return true;
          }

          @Override
          public boolean isClosed() {
            return true;
          }
        };
    Connection connection =
        new Connection() {
          @Override
          public Socket getSocket() {
            return socket;
          }
        };
    JedisRequest request = request(connection, Protocol.Command.GET);
    request.capturePeerAddress();

    assertThat(request.getPeerAddress()).isNull();
  }

  @Test
  void laterCaptureReplacesEarlierPeerAddress() {
    InetSocketAddress first = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    InetSocketAddress second = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380);
    Socket socket =
        new Socket() {
          private SocketAddress address = first;

          @Override
          public SocketAddress getRemoteSocketAddress() {
            SocketAddress current = address;
            address = second;
            return current;
          }

          @Override
          public boolean isConnected() {
            return true;
          }
        };
    Connection connection =
        new Connection() {
          @Override
          public Socket getSocket() {
            return socket;
          }
        };
    JedisRequest request = request(connection, Protocol.Command.GET);
    request.capturePeerAddress();
    request.capturePeerAddress();

    assertThat(request.getPeerAddress()).isEqualTo(second);
  }

  @Test
  void clusterContextIgnoresCommandsOutsideExecute() {

    JedisClusterCommandContext commandContext = JedisClusterCommandContext.create();
    JedisClusterCommandContext previous = JedisClusterCommandContext.install(commandContext);
    try {
      JedisRequest pingRequest =
          requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379));
      pingRequest.capturePeerAddress();

      commandContext.capture(Context.root(), pingRequest);

      assertThat(commandContext.hasRequest()).isFalse();

      commandContext.enterExecute();
      try {
        commandContext.capture(
            Context.root(),
            requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380)));
      } finally {
        commandContext.exitExecute();
      }

      assertThat(commandContext.hasRequest()).isTrue();
    } finally {
      try {
        commandContext.end(null);
      } finally {
        JedisClusterCommandContext.restore(previous);
      }
    }
  }

  @Test
  void clusterContextTracksNestedConnectionAcquisition() {

    JedisClusterCommandContext commandContext = JedisClusterCommandContext.create();
    JedisClusterCommandContext previous = JedisClusterCommandContext.install(commandContext);
    try {
      assertThat(commandContext.isAcquiringConnection()).isFalse();

      // getting a connection for a slot delegates to getting a connection, so the acquisitions nest
      JedisClusterCommandContext.enterConnectionAcquisition();
      JedisClusterCommandContext.enterConnectionAcquisition();
      assertThat(commandContext.isAcquiringConnection()).isTrue();

      JedisClusterCommandContext.exitConnectionAcquisition();
      assertThat(commandContext.isAcquiringConnection()).isTrue();

      JedisClusterCommandContext.exitConnectionAcquisition();
      assertThat(commandContext.isAcquiringConnection()).isFalse();
    } finally {
      try {
        commandContext.end(null);
      } finally {
        JedisClusterCommandContext.restore(previous);
      }
    }
  }

  @Test
  void clusterContextRejectsNestingWithoutClearingOuterContext() {

    AdviceState outerState = JedisClusterCommandInstrumentation.CommandAdvice.onEnter();
    assertThat(outerState).isNotNull();
    JedisClusterCommandContext outer = currentCommandContext();
    try {
      assertThat(JedisClusterCommandInstrumentation.CommandAdvice.onEnter()).isNull();
      assertThat(currentCommandContext()).isSameAs(outer);
    } finally {
      JedisClusterCommandInstrumentation.CommandAdvice.onExit(null, outerState);
    }

    assertThat(currentCommandContext()).isNull();
  }

  @Test
  void clusterContextTracksNestedExecuteCalls() {

    JedisClusterCommandContext commandContext = JedisClusterCommandContext.create();
    JedisClusterCommandContext previous = JedisClusterCommandContext.install(commandContext);
    try {
      commandContext.enterExecute();
      commandContext.enterExecute();
      commandContext.exitExecute();

      assertThat(commandContext.isExecuting()).isTrue();
      commandContext.capture(
          Context.root(),
          requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379)));
      assertThat(commandContext.hasRequest()).isTrue();

      commandContext.exitExecute();
      assertThat(commandContext.isExecuting()).isFalse();
    } finally {
      try {
        commandContext.end(null);
      } finally {
        JedisClusterCommandContext.restore(previous);
      }
    }
  }

  @Test
  void connectionAcquisitionSuppressesOnlyHealthCheck() {

    Connection connection = new Connection();
    JedisClusterCommandContext commandContext = JedisClusterCommandContext.create();
    JedisClusterCommandContext previous = JedisClusterCommandContext.install(commandContext);
    try {
      JedisClusterCommandContext.enterConnectionAcquisition();

      assertThat(
              JedisConnectionInstrumentation.SendCommandNoArgsAdvice.onEnter(
                  connection, Protocol.Command.PING))
          .isNull();

      // jedis 2.0.0 has no CLUSTER command constant, so an ordinary command stands in for the slot
      // cache refresh a missing slot triggers while a connection is being borrowed
      JedisConnectionInstrumentation.AdviceScope refreshScope =
          JedisConnectionInstrumentation.SendCommandNoArgsAdvice.onEnter(
              connection, Protocol.Command.GET);
      assertThat(refreshScope).isNotNull();
      JedisConnectionInstrumentation.SendCommandNoArgsAdvice.stopSpan(null, refreshScope);
    } finally {
      JedisClusterCommandContext.exitConnectionAcquisition();
      try {
        commandContext.end(null);
      } finally {
        JedisClusterCommandContext.restore(previous);
      }
    }
  }

  @Test
  void clusterContextMatchesOnlyCapturedRequest() {

    Connection connection = new Connection();
    JedisClusterCommandContext commandContext = JedisClusterCommandContext.create();
    JedisClusterCommandContext previous = JedisClusterCommandContext.install(commandContext);
    commandContext.enterExecute();
    try {
      commandContext.capture(
          Context.root(),
          request(connection, Protocol.Command.GET, singletonList("key".getBytes(US_ASCII))));

      assertThat(
              commandContext.matchesCapturedRequest(
                  request(
                      connection, Protocol.Command.GET, singletonList("key".getBytes(US_ASCII)))))
          .isTrue();
      assertThat(
              commandContext.matchesCapturedRequest(
                  request(
                      connection, Protocol.Command.GET, singletonList("other".getBytes(US_ASCII)))))
          .isFalse();
      assertThat(
              commandContext.matchesCapturedRequest(
                  request(
                      connection, Protocol.Command.SET, singletonList("key".getBytes(US_ASCII)))))
          .isFalse();
    } finally {
      commandContext.exitExecute();
      try {
        commandContext.end(null);
      } finally {
        JedisClusterCommandContext.restore(previous);
      }
    }
  }

  @Test
  void failedPipelineSendUsesConnectedPeerAddress() {
    InetSocketAddress first = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    InetSocketAddress second = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380);
    MutableConnection connection = new MutableConnection(connectedSocket(first));
    Pipeline pipeline = new Pipeline();

    Queable previous = currentBatch().set(pipeline);
    try {
      JedisConnectionInstrumentation.AdviceScope firstScope =
          JedisConnectionInstrumentation.SendCommandNoArgsAdvice.onEnter(
              connection, Protocol.Command.GET);
      JedisConnectionInstrumentation.SendCommandNoArgsAdvice.stopSpan(null, firstScope);

      connection.setSocket(connectedSocket(second));
      JedisConnectionInstrumentation.AdviceScope failedScope =
          JedisConnectionInstrumentation.SendCommandNoArgsAdvice.onEnter(
              connection, Protocol.Command.GET);
      JedisConnectionInstrumentation.SendCommandNoArgsAdvice.stopSpan(
          new RuntimeException("send failed"), failedScope);
    } finally {
      currentBatch().restore(previous);
    }

    BatchState batchState = JedisPipelineContext.takeBatchState(pipeline);
    assertThat(batchState).isNotNull();
    assertThat(JedisRequest.createPipeline(batchState.getRequests()).getPeerAddress())
        .isEqualTo(second);
  }

  @Test
  void nestedPipelineCaptureRestoresOuterBatch() {
    Pipeline outer = new Pipeline();
    Pipeline inner = new Pipeline();
    JedisRequest outerFirst = request(new Connection(), Protocol.Command.GET);
    JedisRequest innerRequest = request(new Connection(), Protocol.Command.SET);
    JedisRequest outerSecond = request(new Connection(), Protocol.Command.DEL);

    Queable outerPrevious = currentBatch().set(outer);
    try {
      assertThat(JedisPipelineContext.capture(outerFirst)).isTrue();

      Queable innerPrevious = currentBatch().set(inner);
      try {
        assertThat(JedisPipelineContext.capture(innerRequest)).isTrue();
      } finally {
        currentBatch().restore(innerPrevious);
      }

      assertThat(currentBatch().get()).isSameAs(outer);
      assertThat(JedisPipelineContext.capture(outerSecond)).isTrue();
    } finally {
      currentBatch().restore(outerPrevious);
    }

    assertThat(JedisPipelineContext.takeBatchState(outer).getRequests())
        .containsExactly(outerFirst, outerSecond);
    assertThat(JedisPipelineContext.takeBatchState(inner).getRequests())
        .containsExactly(innerRequest);
    assertThat(currentBatch().get()).isNull();
    assertThat(JedisPipelineContext.capture(request(new Connection(), Protocol.Command.GET)))
        .isFalse();
  }

  @Test
  void takingBatchStateClearsRequestsAndTransactionPeer() {
    Transaction transaction = new Transaction();
    InetSocketAddress multiPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest multiRequest = requestWithPeer(multiPeer);
    multiRequest.capturePeerAddress();

    TransactionFraming previousFraming = JedisInstrumentation.MultiAdvice.onEnter();
    try {
      JedisPipelineContext.captureTransactionFramingPeer(multiRequest);
    } finally {
      JedisInstrumentation.MultiAdvice.onExit(transaction, previousFraming);
    }

    JedisRequest first = request(new Connection(), Protocol.Command.GET);
    JedisRequest second = request(new Connection(), Protocol.Command.SET);
    BatchState firstState;
    Queable previousBatch = currentBatch().set(transaction);
    try {
      assertThat(JedisPipelineContext.capture(first)).isTrue();
      firstState = JedisPipelineContext.takeBatchState(transaction);
      assertThat(JedisPipelineContext.takeBatchState(transaction)).isNull();

      assertThat(JedisPipelineContext.capture(second)).isTrue();
    } finally {
      currentBatch().restore(previousBatch);
    }

    assertThat(firstState).isNotNull();
    assertThat(firstState.getRequests()).containsExactly(first);
    assertThat(firstState.getTransactionFramingPeerAddress()).isEqualTo(multiPeer);
    assertThat(
            JedisRequest.createTransaction(
                    firstState.getRequests(), firstState.getTransactionFramingPeerAddress())
                .getPeerAddress())
        .isEqualTo(multiPeer);

    BatchState secondState = JedisPipelineContext.takeBatchState(transaction);
    assertThat(secondState).isNotNull().isNotSameAs(firstState);
    assertThat(secondState.getRequests()).containsExactly(second);
    assertThat(secondState.getTransactionFramingPeerAddress()).isNull();
    assertThat(JedisPipelineContext.takeBatchState(transaction)).isNull();
  }

  @Test
  void nestedMultiFramingPreservesPeerAddress() {
    Transaction transaction = new Transaction();
    InetSocketAddress multiPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest multiRequest = requestWithPeer(multiPeer);
    multiRequest.capturePeerAddress();

    TransactionFraming outerPrevious = JedisInstrumentation.MultiAdvice.onEnter();
    try {
      TransactionFraming innerPrevious = JedisInstrumentation.MultiAdvice.onEnter();
      try {
        JedisPipelineContext.captureTransactionFramingPeer(multiRequest);
      } finally {
        JedisInstrumentation.MultiAdvice.onExit(transaction, innerPrevious);
      }
    } finally {
      JedisInstrumentation.MultiAdvice.onExit(transaction, outerPrevious);
    }

    BatchState batchState = JedisPipelineContext.takeBatchState(transaction);
    assertThat(batchState).isNotNull();
    assertThat(batchState.getTransactionFramingPeerAddress()).isEqualTo(multiPeer);
  }

  @Test
  void failedNestedMultiRestoresOuterFramingPeer() {
    Transaction transaction = new Transaction();
    InetSocketAddress outerPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest outerRequest = requestWithPeer(outerPeer);
    outerRequest.capturePeerAddress();
    JedisRequest innerRequest =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380));
    innerRequest.capturePeerAddress();

    TransactionFraming previous = JedisInstrumentation.MultiAdvice.onEnter();
    try {
      JedisPipelineContext.captureTransactionFramingPeer(outerRequest);
      TransactionFraming innerPrevious = JedisInstrumentation.MultiAdvice.onEnter();
      try {
        JedisPipelineContext.captureTransactionFramingPeer(innerRequest);
      } finally {
        JedisInstrumentation.MultiAdvice.onExit(null, innerPrevious);
      }
      assertThat(currentTransactionFraming().get()).isSameAs(innerPrevious);
    } finally {
      JedisInstrumentation.MultiAdvice.onExit(transaction, previous);
    }

    BatchState batchState = JedisPipelineContext.takeBatchState(transaction);
    assertThat(batchState).isNotNull();
    assertThat(batchState.getTransactionFramingPeerAddress()).isEqualTo(outerPeer);
    assertThat(currentTransactionFraming().get()).isSameAs(previous);
  }

  @Test
  void emptyTransactionConsumesFramingPeer() {
    Transaction transaction = new Transaction();
    JedisRequest multiRequest =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379));
    multiRequest.capturePeerAddress();

    TransactionFraming previous = JedisInstrumentation.MultiAdvice.onEnter();
    try {
      JedisPipelineContext.captureTransactionFramingPeer(multiRequest);
    } finally {
      JedisInstrumentation.MultiAdvice.onExit(transaction, previous);
    }

    JedisTransactionInstrumentation.TransactionState adviceState =
        JedisTransactionInstrumentation.ExecAdvice.onEnter(transaction);
    try {
      assertThat(JedisPipelineContext.takeBatchState(transaction)).isNull();
    } finally {
      JedisTransactionInstrumentation.ExecAdvice.stopSpan(null, null, adviceState);
    }

    assertThat(JedisPipelineContext.inTransactionFraming()).isFalse();
  }

  @ParameterizedTest
  @MethodSource("unreliableSockets")
  void failedTransactionSendKeepsEarlierPeerAddress(Socket unreliableSocket) {
    InetSocketAddress first = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest queuedRequest = requestWithPeer(first);
    queuedRequest.capturePeerAddress();
    JedisRequest transactionRequest =
        JedisRequest.createTransaction(singletonList(queuedRequest), null);
    MutableConnection connection = new MutableConnection(unreliableSocket);

    TransactionFraming previous =
        currentTransactionFraming().set(transactionFraming(transactionRequest));
    try {
      JedisConnectionInstrumentation.AdviceScope failedScope =
          JedisConnectionInstrumentation.SendCommandNoArgsAdvice.onEnter(
              connection, Protocol.Command.EXEC);
      JedisConnectionInstrumentation.SendCommandNoArgsAdvice.stopSpan(
          new RuntimeException("send failed"), failedScope);
    } finally {
      currentTransactionFraming().restore(previous);
    }

    assertThat(transactionRequest.getPeerAddress()).isEqualTo(first);
  }

  @Test
  void ordinaryCommandDoesNotBecomeTransactionFramingPeer() {
    JedisRequest request =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379));
    request.capturePeerAddress();
    Transaction transaction = new Transaction();

    JedisPipelineContext.captureTransactionFramingPeer(request);
    JedisPipelineContext.captureTransactionFramingPeerAddress(transaction, null);

    assertThat(JedisPipelineContext.takeBatchState(transaction)).isNull();
  }

  @Test
  void pipelineUsesLastSuccessfullyObservedPeerAddress() {
    JedisRequest first =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379));
    first.capturePeerAddress();
    JedisRequest second =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380));
    second.capturePeerAddress();

    JedisRequest pipelineRequest = JedisRequest.createPipeline(asList(first, second));

    assertThat(pipelineRequest.getPeerAddress()).isEqualTo(second.getPeerAddress());
  }

  @Test
  void pipelineKeepsEarlierPeerWhenLaterSendHasNoReliableAddress() {
    JedisRequest first =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379));
    first.capturePeerAddress();
    JedisRequest failed =
        requestWithPeer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380));

    JedisRequest pipelineRequest = JedisRequest.createPipeline(asList(first, failed));

    assertThat(pipelineRequest.getPeerAddress()).isEqualTo(first.getPeerAddress());
  }

  @Test
  void transactionUsesExecPeerAddress() {
    InetSocketAddress queuedPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest queuedRequest = requestWithPeer(queuedPeer);
    queuedRequest.capturePeerAddress();
    JedisRequest transactionRequest =
        JedisRequest.createTransaction(singletonList(queuedRequest), queuedPeer);

    InetSocketAddress execPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380);
    JedisRequest execRequest = requestWithPeer(execPeer);

    TransactionFraming previous =
        currentTransactionFraming().set(transactionFraming(transactionRequest));
    try {
      execRequest.capturePeerAddress();
      JedisPipelineContext.captureTransactionFramingPeer(execRequest);
    } finally {
      currentTransactionFraming().restore(previous);
    }

    assertThat(transactionRequest.getPeerAddress()).isEqualTo(execPeer);
  }

  @Test
  void nestedTransactionFramingRestoresOuterRequest() {
    InetSocketAddress outerPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest outerQueuedRequest = requestWithPeer(outerPeer);
    JedisRequest outerTransactionRequest =
        JedisRequest.createTransaction(singletonList(outerQueuedRequest), null);
    JedisRequest outerExecRequest = requestWithPeer(outerPeer);
    outerExecRequest.capturePeerAddress();

    InetSocketAddress innerPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380);
    JedisRequest innerQueuedRequest = requestWithPeer(innerPeer);
    JedisRequest innerTransactionRequest =
        JedisRequest.createTransaction(singletonList(innerQueuedRequest), null);
    JedisRequest innerExecRequest = requestWithPeer(innerPeer);
    innerExecRequest.capturePeerAddress();

    TransactionFraming outerFraming = transactionFraming(outerTransactionRequest);
    TransactionFraming outerPrevious = currentTransactionFraming().set(outerFraming);
    try {
      TransactionFraming innerPrevious =
          currentTransactionFraming().set(transactionFraming(innerTransactionRequest));
      try {
        JedisPipelineContext.captureTransactionFramingPeer(innerExecRequest);
      } finally {
        currentTransactionFraming().restore(innerPrevious);
      }

      assertThat(currentTransactionFraming().get()).isSameAs(outerFraming);
      JedisPipelineContext.captureTransactionFramingPeer(outerExecRequest);
    } finally {
      currentTransactionFraming().restore(outerPrevious);
    }

    assertThat(outerTransactionRequest.getPeerAddress()).isEqualTo(outerPeer);
    assertThat(innerTransactionRequest.getPeerAddress()).isEqualTo(innerPeer);
    assertThat(JedisPipelineContext.inTransactionFraming()).isFalse();
  }

  @Test
  void transactionKeepsLastSuccessfulPeerWhenExecFails() {
    InetSocketAddress queuedPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest queuedRequest = requestWithPeer(queuedPeer);
    queuedRequest.capturePeerAddress();
    JedisRequest transactionRequest =
        JedisRequest.createTransaction(singletonList(queuedRequest), queuedPeer);

    JedisRequest execRequest = requestWithPeer(queuedPeer);

    TransactionFraming previous =
        currentTransactionFraming().set(transactionFraming(transactionRequest));
    try {
      JedisPipelineContext.captureTransactionFramingPeer(execRequest);
    } finally {
      currentTransactionFraming().restore(previous);
    }

    assertThat(transactionRequest.getPeerAddress()).isEqualTo(queuedPeer);
  }

  @Test
  void transactionUsesLastQueuedPeerAfterMulti() {
    InetSocketAddress queuedPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6379);
    JedisRequest queuedRequest = requestWithPeer(queuedPeer);
    queuedRequest.capturePeerAddress();

    InetSocketAddress multiPeer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380);
    JedisRequest transactionRequest =
        JedisRequest.createTransaction(singletonList(queuedRequest), multiPeer);

    assertThat(transactionRequest.getPeerAddress()).isEqualTo(queuedPeer);
  }

  private static JedisRequest requestWithPeer(SocketAddress peerAddress) {
    return request(new MutableConnection(connectedSocket(peerAddress)), Protocol.Command.GET);
  }

  private static JedisRequest request(Connection connection, Protocol.Command command) {
    return request(connection, command, emptyList());
  }

  private static JedisRequest request(
      Connection connection, Protocol.Command command, List<byte[]> args) {
    return requireNonNull(JedisRequest.create(connection, command, args));
  }

  private static Socket connectedSocket(SocketAddress peerAddress) {
    return new Socket() {
      @Override
      public SocketAddress getRemoteSocketAddress() {
        return peerAddress;
      }

      @Override
      public boolean isConnected() {
        return true;
      }
    };
  }

  private static Stream<Socket> unreliableSockets() {
    Socket unconnectedSocket =
        new Socket() {
          @Override
          public SocketAddress getRemoteSocketAddress() {
            return new InetSocketAddress(InetAddress.getLoopbackAddress(), 6380);
          }
        };
    return Stream.of(null, unconnectedSocket);
  }

  private static Stream<InetAddress> resolvedAddresses() throws UnknownHostException {
    return Stream.of(
        InetAddress.getByAddress(new byte[] {127, 0, 0, 1}),
        InetAddress.getByAddress(new byte[16]));
  }

  private static class MutableConnection extends Connection {
    private Socket socket;

    private MutableConnection(Socket socket) {
      this.socket = socket;
    }

    @Override
    public Socket getSocket() {
      return socket;
    }

    private void setSocket(Socket socket) {
      this.socket = socket;
    }
  }
}
