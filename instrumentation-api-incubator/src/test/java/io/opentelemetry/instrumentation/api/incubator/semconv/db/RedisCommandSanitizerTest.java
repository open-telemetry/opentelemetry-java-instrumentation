/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.db;

import static java.util.Arrays.asList;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class RedisCommandSanitizerTest {

  @ParameterizedTest
  @MethodSource("sanitizeArgs")
  void shouldSanitizeExpected(String command, List<String> args, String expected) {
    String result = RedisCommandSanitizer.create(true).sanitize(command, args);
    assertThat(result).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    // Cluster
    "CLUSTER",
    "READONLY",
    "READWRITE",
    // Connection
    "CLIENT",
    "QUIT",
    "SELECT",
    // Hashes
    "HDEL",
    "HEXISTS",
    "HGET",
    "HGETALL",
    "HINCRBY",
    "HINCRBYFLOAT",
    "HKEYS",
    "HLEN",
    "HMGET",
    "HSTRLEN",
    "HVALS",
    // HyperLogLog
    "PFCOUNT",
    "PFMERGE",
    // Keys
    "DEL",
    "DUMP",
    "EXISTS",
    "EXPIRE",
    "EXPIREAT",
    "KEYS",
    "MOVE",
    "OBJECT",
    "PERSIST",
    "PEXPIRE",
    "PEXPIREAT",
    "PTTL",
    "RANDOMKEY",
    "RENAME",
    "RENAMENX",
    "RESTORE",
    "SORT",
    "TOUCH",
    "TTL",
    "TYPE",
    "UNLINK",
    "WAIT",
    // Lists
    "BLMOVE",
    "BLPOP",
    "BRPOP",
    "BRPOPLPUSH",
    "LINDEX",
    "LLEN",
    "LMOVE",
    "LPOP",
    "LRANGE",
    "LTRIM",
    "RPOP",
    "RPOPLPUSH",
    // Pub/Sub
    "PSUBSCRIBE",
    "PUBSUB",
    "PUNSUBSCRIBE",
    "SUBSCRIBE",
    "UNSUBSCRIBE",
    // Server
    "BGREWRITEAOF",
    "BGSAVE",
    "COMMAND",
    "DBSIZE",
    "DEBUG",
    "FLUSHALL",
    "FLUSHDB",
    "INFO",
    "LASTSAVE",
    "LATENCY",
    "LOLWUT",
    "MEMORY",
    "MODULE",
    "MONITOR",
    "PSYNC",
    "REPLICAOF",
    "ROLE",
    "SAVE",
    "SHUTDOWN",
    "SLAVEOF",
    "SLOWLOG",
    "SWAPDB",
    "SYNC",
    "TIME",
    // Sets
    "SCARD",
    "SDIFF",
    "SDIFFSTORE",
    "SINTER",
    "SINTERSTORE",
    "SMEMBERS",
    "SPOP",
    "SRANDMEMBER",
    "SUNION",
    "SUNIONSTORE",
    // Sorted Sets
    "BZPOPMAX",
    "BZPOPMIN",
    "ZCARD",
    "ZINTER",
    "ZINTERSTORE",
    "ZPOPMAX",
    "ZPOPMIN",
    "ZRANGE",
    "ZREMRANGEBYRANK",
    "ZREVRANGE",
    "ZUNION",
    "ZUNIONSTORE",
    // Streams
    "XACK",
    "XCLAIM",
    "XDEL",
    "XGROUP",
    "XINFO",
    "XLEN",
    "XPENDING",
    "XRANGE",
    "XREAD",
    "XREADGROUP",
    "XREVRANGE",
    "XTRIM",
    // Strings
    "BITCOUNT",
    "BITFIELD",
    "BITOP",
    "BITPOS",
    "DECR",
    "DECRBY",
    "GET",
    "GETBIT",
    "GETRANGE",
    "INCR",
    "INCRBY",
    "INCRBYFLOAT",
    "MGET",
    "SETBIT",
    "STRLEN",
    // Transactions
    "DISCARD",
    "EXEC",
    "MULTI",
    "UNWATCH",
    "WATCH"
  })
  void shouldKeepAllArguments(String command) {
    List<String> args = list("arg1", "arg 2");
    String result = RedisCommandSanitizer.create(true).sanitize(command, args);
    assertThat(result).isEqualTo(command + " " + String.join(" ", args));
  }

  @ParameterizedTest
  @CsvSource({
    "GEOADD",
    "GEODIST",
    "GEOHASH",
    "GEOPOS",
    "GEORADIUS",
    "GEORADIUS_RO",
    "GEORADIUSBYMEMBER",
    "GEORADIUSBYMEMBER_RO",
    "GEOSEARCH",
    "GEOSEARCHSTORE"
  })
  void shouldMaskGeospatialCommandArguments(String command) {
    String result =
        RedisCommandSanitizer.create(true).sanitize(command, list("key", "1.0", "2.0", "member"));
    assertThat(result).isEqualTo(command + " key ? ? ?");
  }

  @Test
  void maskAllArgsOfUnknownCommand() {
    String result =
        RedisCommandSanitizer.create(true).sanitize("NEWAUTH", list("password", "secret"));
    assertThat(result).isEqualTo("NEWAUTH ? ?");
  }

  @Test
  void shouldSanitizeAclSetuserPassword() {
    // ACL SETUSER can contain passwords (prefixed with '>') or hashes (prefixed with '#')
    // Command: ACL SETUSER alice on >MySecretPass ~user:alice:* +@read +@write
    String result =
        RedisCommandSanitizer.create(true)
            .sanitize(
                "ACL",
                list(
                    "SETUSER",
                    "alice",
                    "on",
                    ">MySecretPass",
                    "~user:alice:*",
                    "+@read",
                    "+@write"));

    // Only subcommand is kept, all other args are masked to protect sensitive data
    assertThat(result).isEqualTo("ACL SETUSER ? ? ? ? ? ?");
  }

  @Test
  void truncateLongCommand() {
    List<String> args = new ArrayList<>();
    args.add("hash");
    for (int i = 0; i < 10000; i++) {
      args.add("key" + i);
      args.add("value" + i);
    }
    String result = RedisCommandSanitizer.create(true).sanitize("HMSET", args);

    assertThat(result).hasSize(RedisCommandSanitizer.LIMIT);
    assertThat(result).startsWith("HMSET hash key0 ? key1 ?");
  }

  @Test
  void doesNotSplitSurrogatePairWhenTruncating() {
    String argument = repeat('a', RedisCommandSanitizer.LIMIT - 5) + "😀";

    String result = RedisCommandSanitizer.create(true).sanitize("GET", list(argument));

    assertThat(result).hasSize(RedisCommandSanitizer.LIMIT - 1).endsWith("a");
  }

  static Stream<Arguments> sanitizeArgs() {
    return Stream.of(
        // Connection
        Arguments.of("AUTH", list("password"), "AUTH ?"),
        Arguments.of("ECHO", list("sensitive message"), "ECHO ?"),
        Arguments.of("HELLO", list("3", "AUTH", "username", "password"), "HELLO 3 AUTH ? ?"),
        Arguments.of("HELLO", list("3"), "HELLO 3"),
        Arguments.of("PING", list("sensitive message"), "PING ?"),
        // Geo
        Arguments.of("GEOADD", list("locations", "1.0", "2.0", "home"), "GEOADD locations ? ? ?"),
        Arguments.of(
            "GEOSEARCHSTORE",
            list("destination", "source", "FROMLONLAT", "1.0", "2.0"),
            "GEOSEARCHSTORE destination ? ? ? ?"),
        // Hashes
        Arguments.of(
            "HMSET", list("hash", "key1", "value1", "key2", "value2"), "HMSET hash key1 ? key2 ?"),
        Arguments.of(
            "HSET", list("hash", "key1", "value1", "key2", "value2"), "HSET hash key1 ? key2 ?"),
        Arguments.of("HSETNX", list("hash", "key", "value"), "HSETNX hash key ?"),
        // HyperLogLog
        Arguments.of("PFADD", list("hll", "a", "b", "c"), "PFADD hll ? ? ?"),
        // Keys
        Arguments.of(
            "MIGRATE",
            list("127.0.0.1", "4242", "key", "0", "5000", "AUTH", "password"),
            "MIGRATE 127.0.0.1 4242 key 0 5000 AUTH ?"),
        Arguments.of("RESTORE", list("key", "42", "value"), "RESTORE key 42 ?"),
        // Lists
        Arguments.of(
            "LINSERT", list("list", "BEFORE", "value1", "value2"), "LINSERT list BEFORE ? ?"),
        Arguments.of("LPOS", list("list", "value"), "LPOS list ?"),
        Arguments.of("LPUSH", list("list", "value1", "value2"), "LPUSH list ? ?"),
        Arguments.of("LPUSHX", list("list", "value1", "value2"), "LPUSHX list ? ?"),
        Arguments.of("LREM", list("list", "2", "value"), "LREM list ? ?"),
        Arguments.of("LSET", list("list", "2", "value"), "LSET list ? ?"),
        Arguments.of("RPUSH", list("list", "value1", "value2"), "RPUSH list ? ?"),
        Arguments.of("RPUSHX", list("list", "value1", "value2"), "RPUSHX list ? ?"),
        // Pub/Sub
        Arguments.of("PUBLISH", list("channel", "message"), "PUBLISH channel ?"),
        // Scripting
        Arguments.of("EVAL", list("script", "2", "key1", "key2", "value"), "EVAL ? 2 key1 key2 ?"),
        Arguments.of("EVALSHA", list("sha1", "0", "value1", "value2"), "EVALSHA sha1 0 ? ?"),
        Arguments.of("SCRIPT", list("LOAD", "return 'secret'"), "SCRIPT LOAD ?"),
        Arguments.of("SCRIPT", list("EXISTS", "sha1"), "SCRIPT EXISTS ?"),
        // Sets),
        Arguments.of("SADD", list("set", "value1", "value2"), "SADD set ? ?"),
        Arguments.of("SISMEMBER", list("set", "value"), "SISMEMBER set ?"),
        Arguments.of("SMISMEMBER", list("set", "value1", "value2"), "SMISMEMBER set ? ?"),
        Arguments.of("SMOVE", list("set1", "set2", "value"), "SMOVE set1 set2 ?"),
        Arguments.of("SREM", list("set", "value1", "value2"), "SREM set ? ?"),
        // Server
        Arguments.of(
            "CONFIG", list("SET", "masterpassword", "password"), "CONFIG SET masterpassword ?"),
        // Sorted Sets
        Arguments.of("ZADD", list("sset", "1", "value1", "2", "value2"), "ZADD sset ? ? ? ?"),
        Arguments.of("ZCOUNT", list("sset", "1", "10"), "ZCOUNT sset ? ?"),
        Arguments.of("ZINCRBY", list("sset", "1", "value"), "ZINCRBY sset ? ?"),
        Arguments.of("ZLEXCOUNT", list("sset", "1", "10"), "ZLEXCOUNT sset ? ?"),
        Arguments.of("ZMSCORE", list("sset", "value1", "value2"), "ZMSCORE sset ? ?"),
        Arguments.of("ZRANGEBYLEX", list("sset", "1", "10"), "ZRANGEBYLEX sset ? ?"),
        Arguments.of("ZRANGEBYSCORE", list("sset", "1", "10"), "ZRANGEBYSCORE sset ? ?"),
        Arguments.of("ZRANK", list("sset", "value"), "ZRANK sset ?"),
        Arguments.of("ZREM", list("sset", "value1", "value2"), "ZREM sset ? ?"),
        Arguments.of("ZREMRANGEBYLEX", list("sset", "1", "10"), "ZREMRANGEBYLEX sset ? ?"),
        Arguments.of("ZREMRANGEBYSCORE", list("sset", "1", "10"), "ZREMRANGEBYSCORE sset ? ?"),
        Arguments.of("ZREVRANGEBYLEX", list("sset", "1", "10"), "ZREVRANGEBYLEX sset ? ?"),
        Arguments.of("ZREVRANGEBYSCORE", list("sset", "1", "10"), "ZREVRANGEBYSCORE sset ? ?"),
        Arguments.of("ZREVRANK", list("sset", "value"), "ZREVRANK sset ?"),
        Arguments.of("ZSCORE", list("sset", "value"), "ZSCORE sset ?"),
        // Streams
        Arguments.of(
            "XADD",
            list("stream", "*", "key1", "value1", "key2", "value2"),
            "XADD stream ? ? ? ? ?"),
        // Strings
        Arguments.of("APPEND", list("key", "value"), "APPEND key ?"),
        Arguments.of("GETSET", list("key", "value"), "GETSET key ?"),
        Arguments.of("MSET", list("key1", "value1", "key2", "value2"), "MSET key1 ? key2 ?"),
        Arguments.of("MSETNX", list("key1", "value1", "key2", "value2"), "MSETNX key1 ? key2 ?"),
        Arguments.of("PSETEX", list("key", "10000", "value"), "PSETEX key 10000 ?"),
        Arguments.of("SET", list("key", "value"), "SET key ?"),
        Arguments.of("SETEX", list("key", "10", "value"), "SETEX key 10 ?"),
        Arguments.of("SETNX", list("key", "value"), "SETNX key ?"),
        Arguments.of(
            "SCAN", list("0", "MATCH", "user:alice*", "COUNT", "100"), "SCAN 0 ? ? ?"),
        Arguments.of(
            "HSCAN",
            list("hash", "0", "MATCH", "email:*", "COUNT", "100"),
            "HSCAN hash 0 ? ? ? ?"),
        Arguments.of(
            "SSCAN",
            list("set", "0", "MATCH", "alice*", "COUNT", "100"),
            "SSCAN set 0 ? ? ? ?"),
        Arguments.of(
            "ZSCAN",
            list("sorted", "0", "MATCH", "account:*", "COUNT", "100"),
            "ZSCAN sorted 0 ? ? ? ?"),
        Arguments.of("STRALGO", list("LCS", "key1", "key2", "LEN"), "STRALGO LCS key1 ? ?"),
        Arguments.of("SETRANGE", list("key", "42", "value"), "SETRANGE key ? ?"));
  }

  static List<String> list(String... args) {
    return asList(args);
  }

  private static String repeat(char value, int count) {
    StringBuilder result = new StringBuilder(count);
    for (int i = 0; i < count; i++) {
      result.append(value);
    }
    return result.toString();
  }
}
