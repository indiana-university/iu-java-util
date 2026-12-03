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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.Test;

import edu.iu.IdGenerator;
import edu.iu.client.IuJson;
import edu.iu.client.IuJsonAdapter;
import edu.iu.client.IuJsonPropertyNameFormat;

@SuppressWarnings({ "javadoc" })
public class JsonProxyTest {

	class Opaque {
	}

	interface JsonBackedInterface {
		String getFoo();

		String getLowerSnakeFoo();

		String getUpperSnakeFoo();

		boolean isNotThere();

		int getNumber();

		void unsupported();

		Opaque getOpaque();

		default String getBar() {
			return "baz";
		}
		
		boolean equals(String foo);
		
		boolean equals(String foo, String bar);
	}

	interface PrimitiveDefaults {
		default int getCount() {
			return 42;
		}

		int getPlain();
	}

	interface TransientDefault {
		@jakarta.json.bind.annotation.JsonbTransient
		default int getHidden() {
			return 42;
		}
	}

	@Test
	public void testPrimitiveNullUsesDefaultMethod() {
		final var nulls = IuJson.wrap(IuJson.object().addNull("count").addNull("plain").build(),
				PrimitiveDefaults.class);
		assertEquals(42, nulls.getCount());
		assertEquals(0, nulls.getPlain());
		assertEquals(42, IuJson.wrap(IuJson.object().build(), PrimitiveDefaults.class).getCount());
		assertEquals(7, IuJson.wrap(IuJson.object().add("count", 7).build(), PrimitiveDefaults.class).getCount());
	}

	@Test
	public void testHasValue() {
		final var data = IuJson.wrap(IuJson.object().add("count", 7).addNull("plain").build(), PrimitiveDefaults.class);
		assertTrue(IuJson.hasValue(data, "count"));
		assertFalse(IuJson.hasValue(data, "plain"));
		assertFalse(IuJson.hasValue(data, "missing"));
		assertFalse(IuJson.hasValue(null, "count"));
		assertFalse(IuJson.hasValue(new Object(), "count"));
		final var foreign = Proxy.newProxyInstance(PrimitiveDefaults.class.getClassLoader(),
				new Class<?>[] { PrimitiveDefaults.class }, (proxy, method, args) -> null);
		assertFalse(IuJson.hasValue(foreign, "count"));

		// reading a getter first doesn't change the answer
		final var nulls = IuJson.wrap(IuJson.object().addNull("count").addNull("plain").build(),
				PrimitiveDefaults.class);
		assertEquals(42, nulls.getCount());
		assertEquals(0, nulls.getPlain());
		assertFalse(IuJson.hasValue(nulls, "count"));
		assertFalse(IuJson.hasValue(nulls, "plain"));
		assertEquals(7, data.getCount());
		assertTrue(IuJson.hasValue(data, "count"));

		// by the JSON name a getter reads, not its Java property name
		final var snake = IuJson.wrap(IuJson.object().add("lower_snake_foo", "a").build(), JsonBackedInterface.class,
				IuJsonPropertyNameFormat.LOWER_CASE_WITH_UNDERSCORES, IuJsonAdapter::of);
		assertEquals("a", snake.getLowerSnakeFoo());
		assertTrue(IuJson.hasValue(snake, "lower_snake_foo"));
		assertFalse(IuJson.hasValue(snake, "lowerSnakeFoo"));

		// a transient getter reads as absent, whatever the JSON holds
		final var hidden = IuJson.wrap(IuJson.object().add("hidden", 7).build(), TransientDefault.class);
		assertEquals(42, hidden.getHidden());
		assertTrue(IuJson.hasValue(hidden, "hidden"));

		assertTrue(IuJson.isWrapped(data));
		assertFalse(IuJson.isWrapped(null));
		assertFalse(IuJson.isWrapped(new Object()));
		assertFalse(IuJson.isWrapped(foreign));
	}

	interface JsonBackedInterfaceReference {
		JsonBackedInterface getData();
	}

	@Test
	public void testProxyMethods() {
		final var foobar = IuJson.object().add("foo", "bar").build();
		final var data = IuJson.wrap(foobar, JsonBackedInterface.class);
		assertSame(foobar, IuJson.unwrap(data));
		final var data2 = IuJson.wrap(IuJson.object().add("foo", "baz").build(), JsonBackedInterface.class);
		final var data3 = IuJson.wrap(IuJson.object().add("foo", "baz").build(), JsonBackedInterface.class);
		assertEquals("bar", data.getFoo());
		// names properties, never their values
		assertEquals("JsonBackedInterface[foo]", data.toString());
		final var secret = IdGenerator.generateId();
		final var withSecret = IuJson.wrap(IuJson.object().add("foo", "bar").add("k", secret).build(),
				JsonBackedInterface.class);
		assertEquals("JsonBackedInterface[foo, k]", withSecret.toString());
		assertFalse(withSecret.toString().contains(secret));
		assertFalse(withSecret.toString().contains("bar"));
		assertEquals(foobar.hashCode(), data.hashCode());
		assertNotEquals(data, data2);
		assertNotEquals(data, null);
		assertNotEquals(data, new Object());
		assertNotEquals(data, Proxy.newProxyInstance(JsonBackedInterface.class.getClassLoader(),
				new Class<?>[] { JsonBackedInterface.class }, (proxy, method, args) -> {
					fail();
					return null;
				}));
		assertEquals(data3, data2);
		assertFalse(data.isNotThere());
		assertThrows(UnsupportedOperationException.class, data::unsupported);

		assertEquals(data,
				IuJson.wrap(IuJson.object().add("data", foobar).build(), JsonBackedInterfaceReference.class, t -> {
					if (t == JsonBackedInterface.class)
						return IuJsonAdapter.from(v -> IuJson.wrap(v.asJsonObject(), JsonBackedInterface.class),
								IuJson::unwrap);
					else
						return IuJsonAdapter.of(t);
				}).getData());

		final var snake = IuJson.object().add("lower_snake_foo", "little snek").add("UPPER_SNAKE_FOO", "BIG SNEK")
				.build();
		final var identity = IuJson.wrap(snake, JsonBackedInterface.class);
		assertNull(identity.getLowerSnakeFoo());
		assertNull(identity.getUpperSnakeFoo());
		final var data4 = IuJson.wrap(snake, JsonBackedInterface.class,
				IuJsonPropertyNameFormat.LOWER_CASE_WITH_UNDERSCORES, IuJsonAdapter::of);
		assertEquals("little snek", data4.getLowerSnakeFoo());
		assertNull(data4.getUpperSnakeFoo());
		final var data5 = IuJson.wrap(snake, JsonBackedInterface.class,
				IuJsonPropertyNameFormat.UPPER_CASE_WITH_UNDERSCORES, IuJsonAdapter::of);
		assertEquals("BIG SNEK", data5.getUpperSnakeFoo());
		assertNull(data5.getLowerSnakeFoo());
	}

	interface Acronyms {
		String getURL();

		boolean isOK();
	}

	@Test
	public void testNamesPropertiesAsIntrospectorDoes() {
		final var data = IuJson.wrap(IuJson.object().add("URL", "u").add("OK", true).build(), Acronyms.class);
		assertEquals("u", data.getURL());
		assertTrue(data.isOK());
	}

	interface GenericBase<T> {
		T getValue();

		java.util.List<T> getValues();
	}

	interface IntegerBacked extends GenericBase<Integer> {
	}

	@Test
	public void testResolvesTypeVariablesOfSuperInterface() {
		final var data = IuJson.wrap(
				IuJson.object().add("value", 1).add("values", IuJson.array().add(2).add(3)).build(),
				IntegerBacked.class);
		assertEquals(1, data.getValue());
		assertEquals(java.util.List.of(2, 3), data.getValues());
	}

	@Test
	public void testEquals() {
		final var data = IuJson.wrap(IuJson.object().build(), JsonBackedInterface.class);
		assertNull(data.getFoo());
		assertNull(data.getFoo());
		assertThrows(UnsupportedOperationException.class, () -> data.equals("foo"));
		assertThrows(UnsupportedOperationException.class, () -> data.equals("foo", "bar"));
	}

	@Test
	public void testDefault() {
		final var data = IuJson.wrap(IuJson.object().build(), JsonBackedInterface.class);
		assertEquals("baz", data.getBar());
		assertEquals("baz", data.getBar());
		final var data2 = IuJson.wrap(IuJson.object().add("bar", "foo").build(), JsonBackedInterface.class);
		assertEquals("foo", data2.getBar());
		assertEquals("foo", data2.getBar());
	}

	@Test
	public void testOpaque() {
		final var data = IuJson.wrap(IuJson.object().build(), JsonBackedInterface.class);
		assertNull(data.getOpaque());
		assertNull(data.getOpaque());
		final var data2 = IuJson.wrap(IuJson.object().add("opaque", "foo").build(), JsonBackedInterface.class);
		assertThrows(UnsupportedOperationException.class, data2::getOpaque);
	}

	@Test
	public void testInvalid() {
		final var data = IuJson.wrap(IuJson.object().add("number", "foobar").build(), JsonBackedInterface.class);
		assertThrows(IllegalArgumentException.class, data::getNumber);
	}

}
