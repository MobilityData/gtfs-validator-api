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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;

class FeedDownloaderTest {

  private static final byte[] FEED = "feed bytes".getBytes(StandardCharsets.UTF_8);

  @TempDir Path tempDir;

  private HttpServer server;
  private final List<String> requestedPaths = new CopyOnWriteArrayList<>();
  private VersionProvider versionProvider;

  @BeforeEach
  void startServer() throws Exception {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          requestedPaths.add(path);
          switch (path) {
            case "/feed.zip" -> {
              exchange.sendResponseHeaders(200, FEED.length);
              exchange.getResponseBody().write(FEED);
            }
            case "/redirect-to-ipv6-loopback" -> {
              exchange.getResponseHeaders().add("Location", "http://[::1]:" + port() + "/feed.zip");
              exchange.sendResponseHeaders(302, -1);
            }
            default -> exchange.sendResponseHeaders(404, -1);
          }
          exchange.close();
        });
    server.start();
    versionProvider = mock(VersionProvider.class);
    when(versionProvider.getValidatorVersion()).thenReturn("test");
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private int port() {
    return server.getAddress().getPort();
  }

  private URI url(String path) {
    return URI.create("http://127.0.0.1:" + port() + path);
  }

  @Test
  void downloadsFeedFromAllowedAddress() throws Exception {
    FeedDownloader downloader = new FeedDownloader(address -> true, versionProvider);
    Path target = tempDir.resolve("feed.zip");

    downloader.download(url("/feed.zip"), target);

    assertArrayEquals(FEED, Files.readAllBytes(target));
  }

  @Test
  void rejectsLoopbackByDefault() {
    FeedDownloader downloader = new FeedDownloader(false, versionProvider);

    ApiException e =
        assertThrows(
            ApiException.class,
            () -> downloader.download(url("/feed.zip"), tempDir.resolve("feed.zip")));

    assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
    assertEquals("invalid_url", e.getCode());
    assertTrue(requestedPaths.isEmpty(), "no request may reach the blocked address");
  }

  @Test
  void rejectsRedirectToBlockedAddress() {
    InetAddress ipv4Loopback = InetAddress.getLoopbackAddress();
    FeedDownloader downloader =
        new FeedDownloader(address -> address.equals(ipv4Loopback), versionProvider);

    ApiException e =
        assertThrows(
            ApiException.class,
            () ->
                downloader.download(
                    url("/redirect-to-ipv6-loopback"), tempDir.resolve("feed.zip")));

    assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
    assertEquals("invalid_url", e.getCode());
    assertEquals(List.of("/redirect-to-ipv6-loopback"), requestedPaths);
  }

  @Test
  void reportsHttpErrorsAsDownloadFailed() {
    FeedDownloader downloader = new FeedDownloader(true, versionProvider);

    ApiException e =
        assertThrows(
            ApiException.class,
            () -> downloader.download(url("/missing.zip"), tempDir.resolve("feed.zip")));

    assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, e.getStatus());
    assertEquals("download_failed", e.getCode());
  }
}
