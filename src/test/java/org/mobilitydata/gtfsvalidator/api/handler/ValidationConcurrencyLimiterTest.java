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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ValidationConcurrencyLimiterTest {

  @Test
  void unsetLimitNeverRejects() {
    ValidationConcurrencyLimiter limiter = new ValidationConcurrencyLimiter(null, 30);
    for (int i = 0; i < 100; i++) {
      limiter.acquire();
    }
    assertNull(limiter.getMaxConcurrentValidations());
  }

  @Test
  void rejectsWhenAllSlotsAreTaken() {
    ValidationConcurrencyLimiter limiter = new ValidationConcurrencyLimiter(2, 15);
    limiter.acquire();
    limiter.acquire();

    RateLimitedException ex = assertThrows(RateLimitedException.class, limiter::acquire);
    assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.getStatus());
    assertEquals("rate_limited", ex.getCode());
    assertEquals(15, ex.getRetryAfterSeconds());
  }

  @Test
  void closingAPermitFreesItsSlot() {
    ValidationConcurrencyLimiter limiter = new ValidationConcurrencyLimiter(1, 30);
    limiter.acquire().close();
    assertDoesNotThrow(limiter::acquire);
  }

  @Test
  void closingAPermitTwiceFreesOnlyOneSlot() {
    ValidationConcurrencyLimiter limiter = new ValidationConcurrencyLimiter(1, 30);
    ValidationConcurrencyLimiter.Permit permit = limiter.acquire();
    permit.close();
    permit.close();

    limiter.acquire();
    assertThrows(RateLimitedException.class, limiter::acquire);
  }

  @Test
  void rejectsInvalidSettings() {
    assertThrows(IllegalArgumentException.class, () -> new ValidationConcurrencyLimiter(0, 30));
    assertThrows(IllegalArgumentException.class, () -> new ValidationConcurrencyLimiter(1, 0));
  }
}
