package com.focusflow.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

public class AiRateLimiter {

	private static final Duration WINDOW = Duration.ofHours(1);

	private final int capacity;
	private final Clock clock;
	private final Object lock = new Object();
	private final Map<Long, Integer> counts = new HashMap<>();
	private final PriorityQueue<Expiry> expiries =
			new PriorityQueue<>(Comparator.comparing(Expiry::at));

	private record Expiry(long ownerId, Instant at) {}

	public AiRateLimiter(AiRateLimitProperties properties, Clock clock) {
		this.capacity = properties.perHour();
		this.clock = clock;
	}

	public Reservation reserve(long ownerId) {
		synchronized (lock) {
			pruneExpired();
			int count = counts.getOrDefault(ownerId, 0);
			if (count >= capacity) {
				throw new AiRateLimitedException();
			}
			counts.put(ownerId, count + 1);
			return new Reservation(ownerId);
		}
	}

	private void pruneExpired() {
		Instant now = clock.instant();
		while (!expiries.isEmpty() && !expiries.peek().at().isAfter(now)) {
			decrement(expiries.remove().ownerId());
		}
	}

	private void decrement(long ownerId) {
		int remaining = counts.get(ownerId) - 1;
		if (remaining == 0) {
			counts.remove(ownerId);
		} else {
			counts.put(ownerId, remaining);
		}
	}

	public final class Reservation {

		private final long ownerId;
		private boolean terminal;

		private Reservation(long ownerId) {
			this.ownerId = ownerId;
		}

		public void commit() {
			synchronized (lock) {
				if (terminal) {
					return;
				}
				terminal = true;
				expiries.add(new Expiry(ownerId, clock.instant().plus(WINDOW)));
			}
		}

		public void release() {
			synchronized (lock) {
				if (terminal) {
					return;
				}
				terminal = true;
				decrement(ownerId);
			}
		}
	}
}
