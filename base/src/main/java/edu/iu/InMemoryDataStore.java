/*
 * Copyright © 2026 Indiana University
 * All rights reserved.
 *
 * BSD 3-Clause License
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 
 * - Redistributions of source code must retain the above copyright notice, this
 *   list of conditions and the following disclaimer.
 * 
 * - Redistributions in binary form must reproduce the above copyright notice,
 *   this list of conditions and the following disclaimer in the documentation
 *   and/or other materials provided with the distribution.
 * 
 * - Neither the name of the copyright holder nor the names of its
 *   contributors may be used to endorse or promote products derived from
 *   this software without specific prior written permission.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
 * FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
 * DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
 * CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
 * OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package edu.iu;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory data store implementation.
 */
public class InMemoryDataStore implements IuDataStore {

	private class PurgeTask extends TimerTask {
		@Override
		public void run() {
			final var purgeTime = Instant.now();
			// removes each entry only if it still maps to the expired value tested, so a
			// value stored concurrently under the same key is never swept with it
			data.values().removeIf(p -> p.purgeTime.isBefore(purgeTime));
		}
	}

	private static volatile int n;

	/**
	 * Map key type.
	 */
	static class Key {
		private byte[] key;

		/**
		 * Constructor.
		 * 
		 * @param key key data
		 */
		Key(byte[] key) {
			this.key = key;
		}

		@Override
		public int hashCode() {
			return IuObject.hashCode(key);
		}

		@Override
		public boolean equals(Object obj) {
			if (!IuObject.typeCheck(this, obj))
				return false;

			Key other = (Key) obj;
			return IuObject.equals(key, other.key);
		}

	}

	/**
	 * Listing entry.
	 *
	 * <p>
	 * Holds the key rather than the data it names, and resolves against the map as
	 * it is read, so an entry that expires between being listed and being read
	 * reports as gone rather than serving what it held.
	 * </p>
	 */
	private class Entry implements IuDataStoreEntry {
		private final Key key;

		private Entry(Key key) {
			this.key = key;
		}

		@Override
		public String getName() {
			return IuText.base64Url(key.key);
		}

		@Override
		public Instant getModified() {
			return IuObject.convert(purgeable(key), p -> p.modified);
		}

		@Override
		public byte[] getData() {
			return IuObject.convert(purgeable(key), p -> p.data);
		}
	}

	private static class PurgeableData {
		private byte[] data;
		private Instant purgeTime;
		private Instant modified;

		private PurgeableData(byte[] data, Instant modified, Instant purgeTime) {
			this.data = data;
			this.modified = modified;
			this.purgeTime = purgeTime;
		}
	}

	private final Map<Key, PurgeableData> data = new ConcurrentHashMap<>();
	private final Timer purgeTimer = new Timer("in-memory-purge-" + (++n), true);

	/**
	 * Default constructor
	 */
	public InMemoryDataStore() {
		purgeTimer.schedule(new PurgeTask(), 1500L, 1500L);
	}

	/**
	 * Computes the purge time for a value stored now.
	 *
	 * @param now time the value is stored
	 * @param ttl time to live; {@literal null} for no expiration
	 * @return purge time; {@link Instant#MAX} if {@code ttl} is {@literal null}
	 */
	static Instant purgeTime(Instant now, Duration ttl) {
		if (ttl == null)
			return Instant.MAX;
		else
			return now.plus(ttl);
	}

	@Override
	public Iterable<IuDataStoreEntry> list() {
		return IuIterable.map(data.keySet(), Entry::new);
	}

	/**
	 * Gets the unexpired entry stored for a key, purging it if it has expired since
	 * the last sweep.
	 *
	 * @param dkey map key
	 * @return entry stored for {@code dkey}; null if none is stored or the entry
	 *         has expired
	 */
	private PurgeableData purgeable(Key dkey) {
		final var purgeable = data.get(dkey);

		if (purgeable != null //
				&& purgeable.purgeTime.isBefore(Instant.now())) {
			// conditional, so a value stored concurrently by putIfAbsent() or
			// getAndPut() after the expired one was read is left in place
			data.remove(dkey, purgeable);
			return null;
		}

		return purgeable;
	}

	/**
	 * Gets the unexpired entry stored for a key.
	 *
	 * @param key data key
	 * @return entry stored for {@code key}; null if none is stored or the entry has
	 *         expired
	 */
	private PurgeableData purgeable(byte[] key) {
		Objects.requireNonNull(key, "key is required");
		return purgeable(new Key(key));
	}

	@Override
	public byte[] get(byte[] key) {
		return IuObject.convert(purgeable(key), p -> p.data);
	}

	@Override
	public Instant lastModified(byte[] key) {
		return IuObject.convert(purgeable(key), p -> p.modified);
	}

	@Override
	public void put(byte[] key, byte[] value) {
		put(key, value, Duration.ofMinutes(15L));
	}

	@Override
	public void put(byte[] key, byte[] value, Duration ttl) {
		Objects.requireNonNull(key, "key is required");

		final var dkey = new Key(key);
		if (value == null)
			this.data.remove(dkey);
		else {
			final var now = Instant.now();
			this.data.put(dkey, new PurgeableData(value, now, purgeTime(now, ttl)));
		}
	}

	@Override
	public boolean putIfAbsent(byte[] key, byte[] value, Duration ttl) {
		Objects.requireNonNull(key, "key is required");
		Objects.requireNonNull(value, "value is required");

		final var dkey = new Key(key);
		final var now = Instant.now();
		final var candidate = new PurgeableData(value, now, purgeTime(now, ttl));

		// merge() calls the remapping function only when an entry is already present,
		// so a fresh key is stored as candidate without it running at all; either way
		// the whole decision is made under the map's own per-bin lock, which is what
		// keeps two racing callers from both reading "absent"
		final var stored = this.data.merge(dkey, candidate,
				(current, ignored) -> current.purgeTime.isBefore(now) ? candidate : current);

		return stored == candidate;
	}

	@Override
	public byte[] getAndPut(byte[] key, byte[] value, Duration ttl) {
		Objects.requireNonNull(key, "key is required");
		Objects.requireNonNull(value, "value is required");

		final var dkey = new Key(key);
		final var now = Instant.now();
		final var previous = new PurgeableData[1];

		// compute() runs under the map's per-bin lock, so the read of whatever was
		// there and the write of the replacement happen as one step; a racing caller
		// either runs entirely before or entirely after, never interleaved with it
		this.data.compute(dkey, (k, current) -> {
			previous[0] = (current != null && !current.purgeTime.isBefore(now)) ? current : null;
			return new PurgeableData(value, now, purgeTime(now, ttl));
		});

		return previous[0] == null ? null : previous[0].data;
	}

}
