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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHeaders;
import org.mobilitydata.gtfsvalidator.api.handler.PublicAddressDnsResolver.BlockedAddressException;
import org.mobilitydata.gtfsvalidator.util.HttpGetUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Downloads the feed of a validate-by-URL request.
 *
 * <p>Unless {@code gtfs.validator.url.allow-private-addresses} is set, only public addresses can be
 * reached, so the endpoint cannot be used to make requests to the deployment's internal network or
 * to the cloud metadata endpoint.
 */
@Component
public class FeedDownloader {

  private final Predicate<InetAddress> allowedAddress;
  private final VersionProvider versionProvider;

  @Autowired
  public FeedDownloader(
      @Value("${gtfs.validator.url.allow-private-addresses:false}") boolean allowPrivateAddresses,
      VersionProvider versionProvider) {
    this(
        allowPrivateAddresses ? address -> true : PublicAddressDnsResolver::isPublicAddress,
        versionProvider);
  }

  FeedDownloader(Predicate<InetAddress> allowedAddress, VersionProvider versionProvider) {
    this.allowedAddress = allowedAddress;
    this.versionProvider = versionProvider;
  }

  /**
   * Downloads {@code url} into {@code target}, following redirects.
   *
   * @throws ApiException {@code 400 invalid_url} if the URL or a redirect points to an address that
   *     is not allowed, {@code 422 download_failed} if the feed could not be downloaded
   */
  public void download(URI url, Path target) {
    HttpGet request = new HttpGet(url);
    request.setHeader(
        HttpHeaders.USER_AGENT, HttpGetUtil.getUserAgent(versionProvider.getValidatorVersion()));
    try (CloseableHttpClient client = newClient()) {
      client.execute(
          request,
          response -> {
            int statusCode = response.getCode();
            if (statusCode < 200 || statusCode >= 300) {
              throw new ApiException(
                  HttpStatus.UNPROCESSABLE_CONTENT,
                  "download_failed",
                  "Could not download the feed: the server answered HTTP " + statusCode + ".");
            }
            HttpEntity entity = response.getEntity();
            try (OutputStream out = Files.newOutputStream(target)) {
              if (entity != null) {
                entity.writeTo(out);
              }
            }
            return null;
          });
    } catch (BlockedAddressException e) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST,
          "invalid_url",
          "Feed URL must point to a public address: " + url,
          e);
    } catch (IOException e) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT, "download_failed", "Could not download the feed.", e);
    }
  }

  private CloseableHttpClient newClient() {
    return HttpClients.custom()
        .setConnectionManager(
            PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new PublicAddressDnsResolver(allowedAddress))
                .build())
        .build();
  }
}
