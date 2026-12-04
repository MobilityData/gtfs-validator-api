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
package org.mobilitydata.gtfsvalidator.api;

import static org.mobilitydata.gtfsvalidator.api.ValidationIntegrationTest.demoFeed;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mobilitydata.gtfsvalidator.api.handler.ValidationConcurrencyLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** Integration tests for {@code gtfs.validator.limits.max-concurrent-validations}. */
@SpringBootTest(
    properties = {
      "gtfs.validator.limits.max-concurrent-validations=1",
      "gtfs.validator.limits.retry-after-seconds=7"
    })
@AutoConfigureMockMvc
class ConcurrencyLimitIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private ValidationConcurrencyLimiter limiter;

  @Test
  void uploadReturns429WhenAllSlotsAreBusy() throws Exception {
    try (ValidationConcurrencyLimiter.Permit busy = limiter.acquire()) {
      mockMvc
          .perform(
              multipart("/v2/validate-upload").file(demoFeed()).accept(MediaType.APPLICATION_JSON))
          .andExpect(status().isTooManyRequests())
          .andExpect(header().string(HttpHeaders.RETRY_AFTER, "7"))
          .andExpect(jsonPath("$.code").value("rate_limited"));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/v2/validate-upload;x=1", "/v2/%76alidate-upload"})
  void pathVariantsOfTheUploadEndpointAreLimitedToo(String path) throws Exception {
    try (ValidationConcurrencyLimiter.Permit busy = limiter.acquire()) {
      mockMvc
          .perform(multipart(URI.create(path)).file(demoFeed()).accept(MediaType.APPLICATION_JSON))
          .andExpect(status().isTooManyRequests())
          .andExpect(jsonPath("$.code").value("rate_limited"));
    }
  }

  @Test
  void rejectionCarriesCorsHeaders() throws Exception {
    try (ValidationConcurrencyLimiter.Permit busy = limiter.acquire()) {
      mockMvc
          .perform(
              multipart("/v2/validate-upload")
                  .file(demoFeed())
                  .header(HttpHeaders.ORIGIN, "https://example.org")
                  .accept(MediaType.APPLICATION_JSON))
          .andExpect(status().isTooManyRequests())
          .andExpect(
              header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://example.org"));
    }
  }

  @Test
  void validateByUrlReturns429BeforeFetchingTheFeed() throws Exception {
    // example.invalid never resolves, so a 429 here means the feed was not fetched.
    try (ValidationConcurrencyLimiter.Permit busy = limiter.acquire()) {
      mockMvc
          .perform(
              post("/v2/validate")
                  .contentType(MediaType.APPLICATION_JSON)
                  .accept(MediaType.APPLICATION_JSON)
                  .content("{\"url\":\"https://example.invalid/gtfs.zip\"}"))
          .andExpect(status().isTooManyRequests())
          .andExpect(header().string(HttpHeaders.RETRY_AFTER, "7"))
          .andExpect(jsonPath("$.code").value("rate_limited"));
    }
  }

  @Test
  void slotIsFreedAfterEachValidation() throws Exception {
    // With a single slot, back-to-back validations only succeed if each one releases it,
    // including when the feed cannot be validated.
    MockMultipartFile notAZip =
        new MockMultipartFile("file", "broken.zip", "application/zip", new byte[] {1, 2, 3});
    mockMvc
        .perform(multipart("/v2/validate-upload").file(notAZip).accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(
            multipart("/v2/validate-upload").file(demoFeed()).accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            multipart("/v2/validate-upload").file(demoFeed()).accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk());
  }

  @Test
  void metadataAdvertisesTheLimit() throws Exception {
    mockMvc
        .perform(get("/v2/metadata").accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.limits.maxConcurrentValidations").value(1));
  }
}
