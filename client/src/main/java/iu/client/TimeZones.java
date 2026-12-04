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
package iu.client;

import java.time.Instant;
import java.time.ZoneId;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

/**
 * Converts {@link TimeZone} and {@link SimpleTimeZone} to and from the zone ID
 * each is written as.
 *
 * <p>
 * A {@link TimeZone} reads with the full rules of the zone its ID names,
 * daylight saving time included. A {@link SimpleTimeZone} reads only from an ID
 * naming a fixed-offset zone, such as {@code UTC} or {@code +05:30}: its rules
 * can't in general be derived from those of a zone whose offset changes, so
 * such a zone is refused rather than read as whatever offset is in effect at
 * the time. For the same reason, a {@link SimpleTimeZone} writes only when its
 * ID reads back as an equal zone.
 * </p>
 */
final class TimeZones {

	private TimeZones() {
	}

	/**
	 * Reads a {@link TimeZone} by zone ID.
	 *
	 * @param text zone ID, as accepted by {@link ZoneId#of(String)}
	 * @return {@link TimeZone} with the full rules of the zone
	 */
	static TimeZone timeZone(String text) {
		return TimeZone.getTimeZone(ZoneId.of(text));
	}

	/**
	 * Reads a {@link SimpleTimeZone} by zone ID.
	 *
	 * @param text zone ID, as accepted by {@link ZoneId#of(String)}
	 * @return {@link SimpleTimeZone} at the zone's fixed offset, with the ID as
	 *         given
	 * @throws IllegalArgumentException if the zone's offset isn't fixed
	 */
	static SimpleTimeZone simpleTimeZone(String text) {
		final var rules = ZoneId.of(text).getRules();
		if (!rules.isFixedOffset())
			throw new IllegalArgumentException("SimpleTimeZone requires a fixed-offset zone; " + text
					+ " changes offset, read it as TimeZone instead");
		return new SimpleTimeZone(rules.getOffset(Instant.EPOCH).getTotalSeconds() * 1000, text);
	}

	/**
	 * Gets the zone ID to write a {@link SimpleTimeZone} as.
	 *
	 * @param value {@link SimpleTimeZone}
	 * @return {@link SimpleTimeZone#getID()}
	 * @throws IllegalArgumentException if the ID doesn't read back as an equal
	 *                                  zone, as when the zone has daylight saving
	 *                                  rules or an offset its ID doesn't name
	 */
	static String simpleTimeZoneId(SimpleTimeZone value) {
		final var id = value.getID();
		if (!value.equals(simpleTimeZone(id)))
			throw new IllegalArgumentException(
					"SimpleTimeZone " + id + " has rules its ID doesn't carry; write it as TimeZone instead");
		return id;
	}

}
