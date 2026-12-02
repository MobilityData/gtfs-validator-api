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
        "224.0.0.1",
        "::",
        "::1",
        "::ffff:127.0.0.1",
        "::ffff:169.254.169.254",
        "::10.0.0.1",
        "64:ff9b::a9fe:a9fe",
        "fe80::1",
        "fc00::1",
        "fd00:ec2::254",
        "ff02::1"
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
        "2001:4860:4860::8888",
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
