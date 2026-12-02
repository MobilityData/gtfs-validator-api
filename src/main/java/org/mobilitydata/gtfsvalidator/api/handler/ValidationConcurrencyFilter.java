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

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.UrlPathHelper;

/**
 * Takes a validation slot from {@link ValidationConcurrencyLimiter} for each validation request and
 * holds it until the response is complete.
 *
 * <p>Running as a filter means a request is rejected before Spring reads the multipart upload, so a
 * rejected upload doesn't get written to disk first. The {@code 429} response is produced by {@link
 * ApiExceptionHandler}, like any other API error.
 */
@Component
public class ValidationConcurrencyFilter extends OncePerRequestFilter {

  private final ValidationConcurrencyLimiter limiter;
  private final HandlerExceptionResolver exceptionResolver;
  private final Set<String> validationPaths;

  public ValidationConcurrencyFilter(
      ValidationConcurrencyLimiter limiter,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver,
      @Value("${openapi.gTFSValidator.base-path:/v2}") String basePath) {
    this.limiter = limiter;
    this.exceptionResolver = exceptionResolver;
    this.validationPaths = Set.of(basePath + "/validate", basePath + "/validate-upload");
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // Decoded and without ;params, so it matches the same requests the controller does.
    String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    return !HttpMethod.POST.matches(request.getMethod()) || !validationPaths.contains(path);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    ValidationConcurrencyLimiter.Permit permit;
    try {
      permit = limiter.acquire();
    } catch (RateLimitedException e) {
      exceptionResolver.resolveException(request, response, null, e);
      return;
    }
    try (permit) {
      chain.doFilter(request, response);
    }
  }
}
