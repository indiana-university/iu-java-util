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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.Locale;

import org.junit.jupiter.api.Test;

@SuppressWarnings("javadoc")
public class IuRuntimeEnvironmentTest {

	@Test
	public void testInvalidPropertyName() {
		assertThrows(IllegalArgumentException.class, () -> IuRuntimeEnvironment.env("@!#$%"));
	}

	@Test
	public void testMissing() {
		final var id = id();
		assertNull(IuRuntimeEnvironment.envOptional(id));
		final var e = assertThrows(NullPointerException.class, () -> IuRuntimeEnvironment.env(id));
		assertEquals("Missing system property " + id + " or environment variable "
				+ id.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_'), e.getMessage());
	}

	@Test
	public void testEnvNameIgnoresDefaultLocale() {
		final var restore = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("tr-TR"));
			final var id = "iu.turkish-locale.missing";
			final var e = assertThrows(NullPointerException.class, () -> IuRuntimeEnvironment.env(id));
			// Turkish upper-cases 'i' to dotted capital I (U+0130) under the default locale
			assertEquals("Missing system property " + id + " or environment variable IU_TURKISH_LOCALE_MISSING",
					e.getMessage());
		} finally {
			Locale.setDefault(restore);
		}
	}

	@Test
	public void testBlank() {
		final var id = id();
		System.setProperty(id, "");
		assertNull(IuRuntimeEnvironment.envOptional(id));
		final var e = assertThrows(NullPointerException.class, () -> IuRuntimeEnvironment.env(id));
		assertEquals("Missing system property " + id + " or environment variable "
				+ id.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_'), e.getMessage());
	}

	@Test
	public void testSet() {
		final var id = id();
		final var val = id();
		System.setProperty(id, val);
		assertEquals(val, IuRuntimeEnvironment.envOptional(id));
		assertEquals(val, IuRuntimeEnvironment.env(id));
	}

	@Test
	public void testFlag() {
		final var id = id();
		assertFalse(IuRuntimeEnvironment.flag(id));

		System.setProperty(id, "true");
		assertTrue(IuRuntimeEnvironment.flag(id));

		System.setProperty(id, "TRUE");
		assertFalse(IuRuntimeEnvironment.flag(id));
	}

	@Test
	public void testBound() {
		final var id = id();
		assertEquals(42, IuRuntimeEnvironment.bound(id, 42));

		System.setProperty(id, " 1 ");
		assertEquals(1, IuRuntimeEnvironment.bound(id, 42));

		System.setProperty(id, "0");
		assertThrows(IllegalArgumentException.class, () -> IuRuntimeEnvironment.bound(id, 42));

		System.setProperty(id, "43");
		assertEquals(43, IuRuntimeEnvironment.bound(id, 42, 45));

		System.setProperty(id, "46");
		assertThrows(IllegalArgumentException.class, () -> IuRuntimeEnvironment.bound(id, 42, 45));
		
		System.setProperty(id, Long.toString((long) Integer.MAX_VALUE + 1L));
		assertThrows(IllegalArgumentException.class, () -> IuRuntimeEnvironment.bound(id, 42));

		System.setProperty(id, "not-a-number");
		assertThrows(IllegalArgumentException.class, () -> IuRuntimeEnvironment.bound(id, 42));
	}

	@Test
	public void testLongBound() {
		final var id = id();
		assertEquals(42L, IuRuntimeEnvironment.longBound(id, 42L));

		System.setProperty(id, Long.toString(Long.MAX_VALUE));
		assertEquals(Long.MAX_VALUE, IuRuntimeEnvironment.longBound(id, 42L));

		System.setProperty(id, "2");
		assertEquals(2L, IuRuntimeEnvironment.longBound(id, 42L, 2L));

		System.setProperty(id, "3");
		assertThrows(IllegalArgumentException.class, () -> IuRuntimeEnvironment.longBound(id, 42L, 2L));
	}

	@Test
	public void testSystemPropertyOverridesEnvironment() {
		// PATH is set in every environment this builds in, so it can demonstrate the
		// precedence every accessor documents: the environment variable is only the
		// fallback, and an in-process setProperty reaches the same switch
		final var fromEnvironment = System.getenv("PATH");
		assumeTrue(fromEnvironment != null && !fromEnvironment.isBlank(), "PATH is not set");
		assertEquals(fromEnvironment, IuRuntimeEnvironment.envOptional("PATH"));

		System.setProperty("PATH", "true");
		try {
			assertEquals("true", IuRuntimeEnvironment.envOptional("PATH"));
			assertTrue(IuRuntimeEnvironment.flag("PATH"));
		} finally {
			System.clearProperty("PATH");
		}

		assertEquals(fromEnvironment, IuRuntimeEnvironment.envOptional("PATH"));
		assertFalse(IuRuntimeEnvironment.flag("PATH"));
	}

	@Test
	public void testConvertingFunction() {
		final var id = id();
		assertNull(IuRuntimeEnvironment.envOptional(id, Integer::valueOf));

		System.setProperty(id, "34");
		// bound to int before asserting: assertEquals(int, T) is ambiguous against its
		// long overload while T is still being inferred
		final int fromOptional = IuRuntimeEnvironment.envOptional(id, Integer::valueOf);
		final int fromRequired = IuRuntimeEnvironment.env(id, Integer::valueOf);
		assertEquals(34, fromOptional);
		assertEquals(34, fromRequired);
	}

	@Test
	public void testRejectedByConvertingFunction() {
		final var id = id();
		System.setProperty(id, "not-a-known-value");

		// a present but unconvertible value must not be reported as a missing one
		assertNull(IuRuntimeEnvironment.envOptional(id, a -> null));
		final var e = assertThrows(NullPointerException.class, () -> IuRuntimeEnvironment.env(id, a -> null));
		assertEquals("Invalid system property " + id + " or environment variable "
				+ id.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_'), e.getMessage());
	}

	private String id() {
		String id;
		do
			id = IdGenerator.generateId();
		while (!Character.isLetter(id.charAt(0)));
		return id;
	}
}
