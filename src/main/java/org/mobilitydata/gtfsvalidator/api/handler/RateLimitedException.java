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

import org.springframework.http.HttpStatus;

/**
 * Thrown when the service is already running as many validations as it allows. Mapped to {@code 429
 * Too Many Requests} with a {@code Retry-After} header by {@link ApiExceptionHandler}.
 */
public class RateLimitedException extends ApiException {

  private final int retryAfterSeconds;

  public RateLimitedException(int retryAfterSeconds) {
    super(
        HttpStatus.TOO_MANY_REQUESTS,
        "rate_limited",
        "The service is busy with other validations. Retry after "
            + retryAfterSeconds
            + " seconds.");
    this.retryAfterSeconds = retryAfterSeconds;
  }

  public int getRetryAfterSeconds() {
    return retryAfterSeconds;
  }
}
