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

import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Caps how many validations run at the same time.
 *
 * <p>Validations are heap- and CPU-intensive, so running an unbounded number of them in parallel
 * can push the service toward an out-of-memory error. When {@code
 * gtfs.validator.limits.max-concurrent-validations} is set and every slot is busy, a new request is
 * rejected right away with {@code 429} and a {@code Retry-After} header instead of being queued.
 * When the property is unset there is no limit.
 */
@Component
public class ValidationConcurrencyLimiter {

  private static final Permit NO_OP_PERMIT = () -> {};

  private final Integer maxConcurrentValidations;
  private final int retryAfterSeconds;
  private final Semaphore slots;

  public ValidationConcurrencyLimiter(
      @Value("${gtfs.validator.limits.max-concurrent-validations:#{null}}")
          Integer maxConcurrentValidations,
      @Value("${gtfs.validator.limits.retry-after-seconds:30}") int retryAfterSeconds) {
    if (maxConcurrentValidations != null && maxConcurrentValidations < 1) {
      throw new IllegalArgumentException(
          "gtfs.validator.limits.max-concurrent-validations must be at least 1, got "
              + maxConcurrentValidations);
    }
    if (retryAfterSeconds < 1) {
      throw new IllegalArgumentException(
          "gtfs.validator.limits.retry-after-seconds must be at least 1, got " + retryAfterSeconds);
    }
    this.maxConcurrentValidations = maxConcurrentValidations;
    this.retryAfterSeconds = retryAfterSeconds;
    this.slots = maxConcurrentValidations == null ? null : new Semaphore(maxConcurrentValidations);
  }

  /**
   * Takes a validation slot without waiting. Close the returned permit when the validation ends.
   *
   * @throws RateLimitedException if every slot is busy
   */
  public Permit acquire() {
    if (slots == null) {
      return NO_OP_PERMIT;
    }
    if (!slots.tryAcquire()) {
      throw new RateLimitedException(retryAfterSeconds);
    }
    AtomicBoolean released = new AtomicBoolean();
    return () -> {
      if (released.compareAndSet(false, true)) {
        slots.release();
      }
    };
  }

  /** The configured limit, or {@code null} when validations are not limited. */
  public Integer getMaxConcurrentValidations() {
    return maxConcurrentValidations;
  }

  /** A taken validation slot. Closing it more than once has no further effect. */
  @FunctionalInterface
  public interface Permit extends AutoCloseable {
    @Override
    void close();
  }
}
