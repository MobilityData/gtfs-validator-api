/*
 * Copyright 2026 MobilityData
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.mobilitydata.gtfsvalidator.api.handler;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;

/**
 * DNS resolver that refuses hosts resolving to an address the feed download must not reach, such as
 * loopback, private networks or the cloud metadata endpoint ({@code 169.254.169.254}).
 *
 * <p>The HTTP client connects only to the addresses returned here, so the check also applies to
 * every redirect hop and cannot be bypassed by a DNS record that changes between a check and the
 * connection.
 */
class PublicAddressDnsResolver extends SystemDefaultDnsResolver {

  private final Predicate<InetAddress> allowedAddress;

  PublicAddressDnsResolver(Predicate<InetAddress> allowedAddress) {
    this.allowedAddress = allowedAddress;
  }

  @Override
  public InetAddress[] resolve(String host) throws UnknownHostException {
    InetAddress[] addresses = super.resolve(host);
    if (!Arrays.stream(addresses).allMatch(allowedAddress)) {
      throw new BlockedAddressException(host);
    }
    return addresses;
  }

  /**
   * IPv4 ranges that are not globally reachable, from the IANA IPv4 special-purpose address
   * registry, plus multicast.
   */
  private static final List<Block> NON_PUBLIC_IPV4 =
      Stream.of(
              "0.0.0.0/8", // "this network"
              "10.0.0.0/8", // private
              "100.64.0.0/10", // carrier-grade NAT
              "127.0.0.0/8", // loopback
              "169.254.0.0/16", // link-local, including the cloud metadata endpoint
              "172.16.0.0/12", // private
              "192.0.0.0/24", // IETF protocol assignments
              "192.0.2.0/24", // documentation (TEST-NET-1)
              "192.88.99.0/24", // deprecated 6to4 relay anycast
              "192.168.0.0/16", // private
              "198.18.0.0/15", // benchmarking
              "198.51.100.0/24", // documentation (TEST-NET-2)
              "203.0.113.0/24", // documentation (TEST-NET-3)
              "224.0.0.0/4", // multicast
              "240.0.0.0/4") // reserved, including the limited broadcast address
          .map(Block::parse)
          .toList();

  /** IPv6 global unicast. Every other IPv6 address is refused. */
  private static final Block GLOBAL_UNICAST_IPV6 = Block.parse("2000::/3");

  /** Ranges inside {@code 2000::/3} that are not globally reachable or embed another address. */
  private static final List<Block> NON_PUBLIC_IPV6 =
      Stream.of(
              "2001::/23", // IETF protocol assignments, including Teredo
              "2001:db8::/32", // documentation
              "2002::/16", // 6to4
              "3fff::/20") // documentation
          .map(Block::parse)
          .toList();

  /** NAT64 well-known prefix, followed by the IPv4 address to reach. */
  private static final Block NAT64 = Block.parse("64:ff9b::/96");

  /** Returns true when {@code address} is a globally reachable unicast address. */
  static boolean isPublicAddress(InetAddress address) {
    byte[] bytes = address.getAddress();
    if (address instanceof Inet4Address) {
      return NON_PUBLIC_IPV4.stream().noneMatch(block -> block.contains(bytes));
    }
    if (NAT64.contains(bytes)) {
      try {
        return isPublicAddress(InetAddress.getByAddress(Arrays.copyOfRange(bytes, 12, 16)));
      } catch (UnknownHostException e) {
        return false;
      }
    }
    return GLOBAL_UNICAST_IPV6.contains(bytes)
        && NON_PUBLIC_IPV6.stream().noneMatch(block -> block.contains(bytes));
  }

  /** A CIDR block, such as {@code 10.0.0.0/8}. */
  private record Block(byte[] prefix, int length) {

    static Block parse(String cidr) {
      int slash = cidr.indexOf('/');
      try {
        // The prefix is a literal address, so no DNS lookup happens here.
        byte[] prefix = InetAddress.getByName(cidr.substring(0, slash)).getAddress();
        return new Block(prefix, Integer.parseInt(cidr.substring(slash + 1)));
      } catch (UnknownHostException e) {
        throw new IllegalArgumentException("Invalid CIDR block: " + cidr, e);
      }
    }

    boolean contains(byte[] address) {
      if (address.length != prefix.length) {
        return false;
      }
      int fullBytes = length / 8;
      if (!Arrays.equals(address, 0, fullBytes, prefix, 0, fullBytes)) {
        return false;
      }
      int remainingBits = length % 8;
      if (remainingBits == 0) {
        return true;
      }
      int mask = 0xff << (8 - remainingBits) & 0xff;
      return (address[fullBytes] & mask) == (prefix[fullBytes] & mask);
    }
  }

  /** Thrown when a host resolves to an address that is not allowed. */
  static class BlockedAddressException extends UnknownHostException {
    BlockedAddressException(String host) {
      super(host + " resolves to an address that is not allowed");
    }
  }
}
