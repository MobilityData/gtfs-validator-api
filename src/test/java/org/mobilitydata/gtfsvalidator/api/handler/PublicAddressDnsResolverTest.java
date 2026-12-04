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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mobilitydata.gtfsvalidator.api.handler.PublicAddressDnsResolver.BlockedAddressException;

class PublicAddressDnsResolverTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "127.0.0.1",
        "0.0.0.0",
        "0.1.2.3",
        "10.0.0.1",
        "172.16.0.1",
        "172.31.255.255",
        "192.168.1.1",
        "169.254.169.254",
        "100.64.0.1",
        "100.127.255.255",
        "192.0.0.1",
        "192.0.2.1",
        "192.88.99.1",
        "198.18.0.1",
        "198.19.255.255",
        "198.51.100.1",
        "203.0.113.1",
        "224.0.0.1",
        "239.255.255.255",
        "240.0.0.1",
        "255.255.255.255",
        "::",
        "::1",
        "::ffff:127.0.0.1",
        "::ffff:169.254.169.254",
        "::10.0.0.1",
        "::8.8.8.8",
        "64:ff9b::a9fe:a9fe",
        "64:ff9b::c612:1",
        "64:ff9b:1::808:808",
        "100::1",
        "fe80::1",
        "fec0::1",
        "fc00::1",
        "fd00:ec2::254",
        "ff02::1",
        "1fff:ffff::1",
        "4000::1",
        "2001::1",
        "2001:1ff:ffff::1",
        "2001:db8::1",
        "2002::1",
        "2002:a9fe:a9fe::1",
        "3fff::1",
        "3fff:fff::1"
      })
  void rejectsNonPublicAddresses(String address) throws Exception {
    assertFalse(PublicAddressDnsResolver.isPublicAddress(InetAddress.getByName(address)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "8.8.8.8",
        "1.1.1.1",
        "100.63.255.255",
        "100.128.0.1",
        "172.32.0.1",
        "192.0.3.1",
        "198.17.255.255",
        "198.20.0.1",
        "223.255.255.1",
        "2001:4860:4860::8888",
        "2001:200::1",
        "2001:dc0::1",
        "2003::1",
        "2a00:1450:4001::1",
        "3fff:1000::1",
        "64:ff9b::808:808"
      })
  void acceptsPublicAddresses(String address) throws Exception {
    assertTrue(PublicAddressDnsResolver.isPublicAddress(InetAddress.getByName(address)));
  }

  @Test
  void resolveRejectsHostWithANonPublicAddress() {
    PublicAddressDnsResolver resolver =
        new PublicAddressDnsResolver(PublicAddressDnsResolver::isPublicAddress);
    assertThrows(BlockedAddressException.class, () -> resolver.resolve("127.0.0.1"));
    assertThrows(BlockedAddressException.class, () -> resolver.resolve("localhost"));
  }

  @Test
  void resolveReturnsAllowedAddresses() throws Exception {
    PublicAddressDnsResolver resolver = new PublicAddressDnsResolver(address -> true);
    assertArrayEquals(
        new InetAddress[] {InetAddress.getByName("127.0.0.1")}, resolver.resolve("127.0.0.1"));
  }
}
