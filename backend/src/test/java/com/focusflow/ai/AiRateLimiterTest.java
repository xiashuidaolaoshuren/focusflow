package com.focusflow.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class AiRateLimiterTest {

	@Test
	void reserveRejectsBeyondCapacityWhileInFlight() {
		AiRateLimiter single = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		single.reserve(7L);
		assertThatThrownBy(() -> single.reserve(7L)).isInstanceOf(AiRateLimitedException.class);

		AiRateLimiter custom = new AiRateLimiter(new AiRateLimitProperties(2), Clock.systemUTC());
		custom.reserve(7L);
		custom.reserve(7L);
		assertThatThrownBy(() -> custom.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void releaseFreesSlotImmediately() {
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		AiRateLimiter.Reservation first = limiter.reserve(7L);
		first.release();

		AiRateLimiter.Reservation replacement = limiter.reserve(7L);
		assertThat(replacement).isNotNull();
	}

	@Test
	void releasingTheSameReservationTwiceDoesNotFreeTheReplacementSlot() {
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		AiRateLimiter.Reservation abandoned = limiter.reserve(7L);
		abandoned.release();
		limiter.reserve(7L);

		abandoned.release();
		abandoned.release();

		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void ownersAreIndependent() {
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		limiter.reserve(7L);
		limiter.reserve(8L);

		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void commitKeepsSlotOccupiedAndReleaseAfterCommitIsANoop() {
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		AiRateLimiter.Reservation reservation = limiter.reserve(7L);
		reservation.commit();

		reservation.release();
		reservation.release();

		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void commitOnReleasedReservationCannotRetakeSlot() {
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		AiRateLimiter.Reservation abandoned = limiter.reserve(7L);
		abandoned.release();
		AiRateLimiter.Reservation replacement = limiter.reserve(7L);

		abandoned.commit();
		replacement.release();

		assertThat(limiter.reserve(7L)).isNotNull();
	}

	@Test
	void duplicateCommitDoesNotConsumeASecondSlot() {
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		AiRateLimiter.Reservation reservation = limiter.reserve(7L);
		reservation.commit();
		reservation.commit();

		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void committedSlotExpiresOneHourAfterCommit() {
		MutableClock clock = new MutableClock(Instant.parse("2026-11-30T09:00:00Z"));
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), clock);
		AiRateLimiter.Reservation reservation = limiter.reserve(7L);
		clock.advance(Duration.ofMinutes(30));
		reservation.commit();

		clock.advance(Duration.ofMinutes(59));
		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);

		clock.advance(Duration.ofMinutes(1));
		assertThat(limiter.reserve(7L)).isNotNull();
	}

	@Test
	void inflightSlotDoesNotExpire() {
		MutableClock clock = new MutableClock(Instant.parse("2026-11-30T09:00:00Z"));
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), clock);
		limiter.reserve(7L);

		clock.advance(Duration.ofHours(2));
		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void staggeredCommitsExpireInCommitOrder() {
		MutableClock clock = new MutableClock(Instant.parse("2026-11-30T09:00:00Z"));
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(2), clock);
		AiRateLimiter.Reservation older = limiter.reserve(7L);
		clock.advance(Duration.ofMinutes(30));
		AiRateLimiter.Reservation newer = limiter.reserve(7L);
		older.commit();
		clock.advance(Duration.ofMinutes(30));
		newer.commit();

		clock.advance(Duration.ofMinutes(29));
		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);

		clock.advance(Duration.ofMinutes(1));
		assertThat(limiter.reserve(7L)).isNotNull();
		assertThatThrownBy(() -> limiter.reserve(7L)).isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void duplicateCommitDoesNotMoveTheExpiryDeadline() {
		MutableClock clock = new MutableClock(Instant.parse("2026-11-30T09:00:00Z"));
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(1), clock);
		AiRateLimiter.Reservation reservation = limiter.reserve(7L);
		reservation.commit();
		clock.advance(Duration.ofMinutes(30));
		reservation.commit();

		clock.advance(Duration.ofMinutes(30));
		assertThat(limiter.reserve(7L)).isNotNull();
	}

	@Test
	void concurrentReservationsAdmitExactlyCapacity() throws Exception {
		int capacity = 5;
		int attempts = 32;
		AiRateLimiter limiter = new AiRateLimiter(new AiRateLimitProperties(capacity), Clock.systemUTC());
		ExecutorService pool = Executors.newFixedThreadPool(attempts);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Boolean>> results = new ArrayList<>();
			for (int i = 0; i < attempts; i++) {
				results.add(pool.submit(() -> {
					start.await();
					try {
						limiter.reserve(42L);
						return true;
					} catch (AiRateLimitedException ex) {
						return false;
					}
				}));
			}
			start.countDown();

			int admitted = 0;
			for (Future<Boolean> result : results) {
				if (result.get(10, TimeUnit.SECONDS)) {
					admitted++;
				}
			}
			assertThat(admitted).isEqualTo(capacity);
		} finally {
			pool.shutdownNow();
		}
	}

	private static final class MutableClock extends Clock {

		private Instant now;

		private MutableClock(Instant start) {
			this.now = start;
		}

		private void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}
}
