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
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.function.Predicate;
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

  /** Returns true when {@code address} is a public unicast address. */
  static boolean isPublicAddress(InetAddress address) {
    if (address.isAnyLocalAddress()
        || address.isLoopbackAddress()
        || address.isLinkLocalAddress()
        || address.isSiteLocalAddress()
        || address.isMulticastAddress()) {
      return false;
    }
    byte[] bytes = address.getAddress();
    if (address instanceof Inet4Address) {
      int first = bytes[0] & 0xff;
      int second = bytes[1] & 0xff;
      // 0.0.0.0/8 ("this network") and 100.64.0.0/10 (carrier-grade NAT).
      return first != 0 && !(first == 100 && (second & 0xc0) == 64);
    }
    // fc00::/7 unique local addresses, e.g. the AWS IPv6 metadata endpoint fd00:ec2::254.
    if ((bytes[0] & 0xfe) == 0xfc) {
      return false;
    }
    // IPv4 embedded in IPv6 (IPv4-compatible ::a.b.c.d and NAT64 64:ff9b::a.b.c.d).
    if (((Inet6Address) address).isIPv4CompatibleAddress() || isNat64(bytes)) {
      try {
        return isPublicAddress(InetAddress.getByAddress(Arrays.copyOfRange(bytes, 12, 16)));
      } catch (UnknownHostException e) {
        return false;
      }
    }
    return true;
  }

  private static boolean isNat64(byte[] bytes) {
    byte[] prefix = {0x00, 0x64, (byte) 0xff, (byte) 0x9b, 0, 0, 0, 0, 0, 0, 0, 0};
    return Arrays.equals(bytes, 0, 12, prefix, 0, 12);
  }

  /** Thrown when a host resolves to an address that is not allowed. */
  static class BlockedAddressException extends UnknownHostException {
    BlockedAddressException(String host) {
      super(host + " resolves to an address that is not allowed");
    }
  }
}
