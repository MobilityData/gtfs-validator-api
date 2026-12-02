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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerExceptionResolver;

class ValidationConcurrencyFilterTest {

  private final ValidationConcurrencyLimiter limiter = new ValidationConcurrencyLimiter(1, 30);
  private final HandlerExceptionResolver resolver = mock(HandlerExceptionResolver.class);
  private final ValidationConcurrencyFilter filter =
      new ValidationConcurrencyFilter(limiter, resolver, "/v2");

  private static MockHttpServletRequest request(String method, String path) {
    return new MockHttpServletRequest(method, path);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/v2/validate",
        "/v2/validate-upload",
        "/v2/validate-upload;x=1",
        "/v2/%76alidate-upload"
      })
  void rejectsBeforeTheRequestIsHandledWhenAllSlotsAreBusy(String path) throws Exception {
    MockHttpServletRequest request = request("POST", path);
    MockHttpServletResponse response = new MockHttpServletResponse();
    FilterChain chain = mock(FilterChain.class);

    try (ValidationConcurrencyLimiter.Permit busy = limiter.acquire()) {
      filter.doFilter(request, response, chain);
    }

    verifyNoInteractions(chain);
    verify(resolver)
        .resolveException(eq(request), eq(response), isNull(), any(RateLimitedException.class));
  }

  @Test
  void holdsTheSlotWhileTheRequestIsHandled() throws Exception {
    FilterChain chain =
        (req, res) -> assertThrows(RateLimitedException.class, () -> limiter.acquire().close());

    filter.doFilter(request("POST", "/v2/validate"), new MockHttpServletResponse(), chain);

    limiter.acquire().close(); // released afterwards
  }

  @Test
  void releasesTheSlotWhenTheRequestFails() throws Exception {
    FilterChain chain =
        (req, res) -> {
          throw new ServletException("boom");
        };

    assertThrows(
        ServletException.class,
        () ->
            filter.doFilter(request("POST", "/v2/validate"), new MockHttpServletResponse(), chain));

    limiter.acquire().close();
  }

  @Test
  void ignoresOtherRequests() throws Exception {
    try (ValidationConcurrencyLimiter.Permit busy = limiter.acquire()) {
      for (MockHttpServletRequest request :
          new MockHttpServletRequest[] {
            request("GET", "/v2/metadata"), request("GET", "/v2/validate")
          }) {
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        verify(chain).doFilter(request, response);
      }
    }
    verifyNoInteractions(resolver);
  }
}
