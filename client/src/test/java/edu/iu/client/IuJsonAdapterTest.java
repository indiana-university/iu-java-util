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
package edu.iu.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.SimpleTimeZone;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import edu.iu.IdGenerator;
import edu.iu.IuEnumerableQueue;
import edu.iu.IuException;
import edu.iu.IuIterable;
import edu.iu.IuObject;
import edu.iu.IuText;
import jakarta.json.JsonArray;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;

@SuppressWarnings("javadoc")
public class IuJsonAdapterTest {

	@Test
	public void testDoesntSupportEverything() {
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(getClass()));
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(ConcurrentHashMap.class));
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(ConcurrentLinkedQueue.class));

		// no adapter for void or Void
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(void.class));
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(Void.class));

		// an EnumSet or EnumMap needs its enum type
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(EnumSet.class));
		assertThrows(UnsupportedOperationException.class, () -> IuJsonAdapter.of(EnumMap.class));
	}

	@Test
	@SuppressWarnings("unchecked")
	public void testFrom() {
		final var from = mock(Function.class);
		final var adapter = IuJsonAdapter.from(from);
		assertThrows(UnsupportedOperationException.class, () -> adapter.toJson(null));
		adapter.fromJson(null);
		verify(from).apply(null);
	}

	public interface Bean {
		String getId();
	}

	@Test
	public void testFromJavaBeans() {
		final var id = IdGenerator.generateId();
		final var adapter = IuJsonAdapter.from(Bean.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of);
		assertEquals(id, adapter.fromJson(adapter.toJson(new Bean() {
			@Override
			public String getId() {
				return id;
			}
		})).getId());
	}

	public static class BeanClass {
		private String id;

		public String getId() {
			return id;
		}

		public void setId(String id) {
			this.id = id;
		}
	}

	public interface ValueAdapterBean {
		List<String> getStrings();
	}

	/**
	 * Creates a value adapter function that converts every {@link String} to a
	 * fixed value, so a test can tell whether the function was consulted.
	 */
	private static Function<Type, IuJsonAdapter<?>> interceptsString(String id) {
		return type -> type == String.class //
				? IuJsonAdapter.from(json -> id, value -> IuJson.string(id)) //
				: IuJsonAdapter.of(type);
	}

	@Test
	public void testAdaptWithValueAdapterConvertsAJavaBean() {
		final var customId = IdGenerator.generateId();

		@SuppressWarnings("unchecked")
		final var adapter = (IuJsonAdapter<BeanClass>) IuJsonAdapter.adapt(BeanClass.class,
				IuJsonPropertyNameFormat.IDENTITY, interceptsString(customId));

		final var value = new BeanClass();
		value.setId(IdGenerator.generateId());

		final var json = adapter.toJson(value).asJsonObject();
		assertEquals(customId, json.getString("id"));
		assertEquals(customId, adapter.fromJson(json).getId());
	}

	@Test
	public void testAdaptWithValueAdapterDoesntInterceptAPlatformType() throws Exception {
		final var customId = IdGenerator.generateId();

		@SuppressWarnings("unchecked")
		final var adapter = (IuJsonAdapter<List<String>>) IuJsonAdapter.adapt(
				ValueAdapterBean.class.getMethod("getStrings").getGenericReturnType(),
				IuJsonPropertyNameFormat.IDENTITY, interceptsString(customId));

		// List is a platform type, so it converts as an array rather than a
		// JavaBean; the function still resolves the item type
		final var json = adapter.toJson(List.of(IdGenerator.generateId())).asJsonArray();
		assertEquals(customId, json.getString(0));
		assertEquals(customId, adapter.fromJson(json).get(0));
	}

	@Test
	public void testAdaptWithValueAdapterDoesntInterceptAPrimitive() {
		@SuppressWarnings("unchecked")
		final var adapter = (IuJsonAdapter<Integer>) IuJsonAdapter.adapt(int.class,
				IuJsonPropertyNameFormat.IDENTITY, interceptsString(IdGenerator.generateId()));

		assertEquals(IuJson.number(42), adapter.toJson(42));
		assertEquals(42, adapter.fromJson(IuJson.number(42)));
	}

	@Test
	public void testAdaptWithValueAdapterDoesntInterceptAnArray() {
		final var customId = IdGenerator.generateId();

		@SuppressWarnings("unchecked")
		final var adapter = (IuJsonAdapter<String[]>) IuJsonAdapter.adapt(String[].class,
				IuJsonPropertyNameFormat.IDENTITY, interceptsString(customId));

		// the array itself isn't a JavaBean; its component type goes through the
		// function
		final var json = adapter.toJson(new String[] { IdGenerator.generateId() }).asJsonArray();
		assertEquals(customId, json.getString(0));
		assertArrayEquals(new String[] { customId }, adapter.fromJson(json));
	}

	@Test
	public void testAdaptWithValueAdapterDoesntInterceptAnEnum() {
		@SuppressWarnings("unchecked")
		final var adapter = (IuJsonAdapter<AdaptEnumTest>) IuJsonAdapter.adapt(AdaptEnumTest.class,
				IuJsonPropertyNameFormat.IDENTITY, interceptsString(IdGenerator.generateId()));

		assertEquals(IuJson.string("FOO"), adapter.toJson(AdaptEnumTest.FOO));
		assertSame(AdaptEnumTest.BAR, adapter.fromJson(IuJson.string("BAR")));
	}

	@Test
	public void testAdaptWithValueAdapterDoesntRecurse() {
		// the function is consulted for every nested type, so recursing is its
		// job: one that doesn't call back in leaves a nested JavaBean unsupported
		@SuppressWarnings("unchecked")
		final var unsupported = (IuJsonAdapter<NestingBean>) IuJsonAdapter.adapt(NestingBean.class,
				IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of);
		assertThrows(UnsupportedOperationException.class, () -> unsupported.toJson(new NestingBean()));

		@SuppressWarnings("unchecked")
		final var recursive = (IuJsonAdapter<NestingBean>) IuJsonAdapter.adapt(NestingBean.class,
				IuJsonPropertyNameFormat.IDENTITY,
				new Function<Type, IuJsonAdapter<?>>() {
					@Override
					public IuJsonAdapter<?> apply(Type type) {
						return IuJsonAdapter.adapt(type, IuJsonPropertyNameFormat.IDENTITY, this);
					}
				});
		assertEquals(IuJson.object().build(), recursive.toJson(new NestingBean()).asJsonObject().getJsonObject("nested"));
	}

	@Test
	public void testFromJavaBeansClass() {
		final var id = IdGenerator.generateId();
		final var adapter = IuJsonAdapter.from(BeanClass.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of);

		final var value = new BeanClass();
		value.setId(id);

		final var json = adapter.toJson(value).asJsonObject();
		assertEquals(IuJson.object().add("id", id).build(), json);
		assertEquals(id, adapter.fromJson(json).getId());
	}

	@Test
	public void testFromJavaBeansHandlesNull() {
		final var adapter = IuJsonAdapter.from(BeanClass.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of);
		assertNull(adapter.fromJson(null));
	}

	@Test
	public void testFromJavaBeansNullConvention() {
		final var adapter = IuJsonAdapter.from(BeanClass.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of);
		assertSame(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));
	}

	@Test
	public void testFromJavaBeansAsMapValue() {
		final var bean = new BeanClass();
		bean.setId(IdGenerator.generateId());

		final Map<String, BeanClass> value = new LinkedHashMap<>();
		value.put("present", bean);
		value.put("absent", null);

		final IuJsonAdapter<Map<String, BeanClass>> adapter = IuJsonAdapter.of(Map.class,
				IuJsonAdapter.from(BeanClass.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of));

		final var json = adapter.toJson(value).asJsonObject();
		assertEquals(IuJson.object() //
				.add("present", IuJson.object().add("id", bean.getId())) //
				.addNull("absent") //
				.build(), json);
		assertNull(adapter.fromJson(json).get("absent"));
	}

	@Test
	public void testFromJavaBeansAsListItem() {
		final var bean = new BeanClass();
		bean.setId(IdGenerator.generateId());

		final IuJsonAdapter<List<BeanClass>> adapter = IuJsonAdapter.of(List.class,
				IuJsonAdapter.from(BeanClass.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of));

		final var json = adapter.toJson(Arrays.asList(bean, null)).asJsonArray();
		assertEquals(IuJson.array() //
				.add(IuJson.object().add("id", bean.getId())) //
				.addNull() //
				.build(), json);
		assertNull(adapter.fromJson(json).get(1));
	}

	/** Declares the two forms that name a bound rather than a type. */
	public interface BoundedBean<T extends CharSequence> {

		/** @return items typed by a wildcard over a JavaBean */
		Iterable<? extends BeanClass> getBeans();

		/** @return items typed by a wildcard the factory knows by name */
		Iterable<? extends CharSequence> getNames();

		/** @return items typed by a variable */
		Iterable<T> getVariable();
	}

	private static Type itemsOf(String property) throws Exception {
		return BoundedBean.class.getMethod(property).getGenericReturnType();
	}

	@Test
	public void testWildcardOverAJavaBeanAdaptsAsItsBound() throws Exception {
		// the caller's function is what knows a bound converts as a JavaBean, so
		// resolving a wildcard has to go back out through it
		final var bean = new BeanClass();
		bean.setId(IdGenerator.generateId());

		final IuJsonAdapter<Iterable<BeanClass>> adapter = IuJsonAdapter.of(itemsOf("getBeans"),
				t -> IuJsonAdapter.adapt(t, IuJsonPropertyNameFormat.IDENTITY));

		assertEquals(IuJson.array().add(IuJson.object().add("id", bean.getId())).build(),
				adapter.toJson(List.of(bean)).asJsonArray());
	}

	@Test
	public void testAWildcardResolvesThroughTheCallersAdapter() throws Exception {
		// the bound alone, rather than an Iterable over it: whether a bound converts
		// as a JavaBean is the caller's to decide, so resolution goes back out to it
		final var wildcard = ((ParameterizedType) itemsOf("getBeans")).getActualTypeArguments()[0];

		final var bean = new BeanClass();
		bean.setId(IdGenerator.generateId());

		final IuJsonAdapter<BeanClass> adapter = IuJsonAdapter.of(wildcard,
				t -> IuJsonAdapter.adapt(t, IuJsonPropertyNameFormat.IDENTITY));

		assertEquals(IuJson.object().add("id", bean.getId()).build(), adapter.toJson(bean).asJsonObject());
	}

	@Test
	public void testWildcardOverAKnownTypeAdaptsAsItsBound() throws Exception {
		final IuJsonAdapter<Iterable<CharSequence>> adapter = IuJsonAdapter.of(itemsOf("getNames"));
		assertEquals(IuJson.array().add("a").build(), adapter.toJson(List.of("a")).asJsonArray());
	}

	@Test
	public void testATypeVariableAdaptsAsItsBound() throws Exception {
		final IuJsonAdapter<Iterable<CharSequence>> adapter = IuJsonAdapter.of(itemsOf("getVariable"));
		assertEquals(IuJson.array().add("b").build(), adapter.toJson(List.of("b")).asJsonArray());
	}

	@Test
	@SuppressWarnings("unchecked")
	public void testTo() {
		final var to = mock(Function.class);
		final var adapter = IuJsonAdapter.to(to);
		assertThrows(UnsupportedOperationException.class, () -> adapter.fromJson(null));
		adapter.toJson(null);
		verify(to).apply(null);
	}

	@Test
	@SuppressWarnings("unchecked")
	public void testFromTo() {
		final var from = mock(Function.class);
		final var to = mock(Function.class);
		final var adapter = IuJsonAdapter.from(from, to);
		adapter.fromJson(null);
		verify(from).apply(null);
		adapter.toJson(null);
		verify(to).apply(null);
	}

	public interface AdaptTest {
		String getFoo();

		Iterable<AdaptTest> getChildren();
	}

	@Test
	public void testAdaptInterface() {
		final var adapter = IuJsonAdapter.adapt(AdaptTest.class, IuJsonPropertyNameFormat.IDENTITY);
		assertThrows(UnsupportedOperationException.class,
				() -> IuJsonAdapter.adapt(Class.class, IuJsonPropertyNameFormat.IDENTITY));
		final var cfoo = IdGenerator.generateId();
		final var child = new AdaptTest() {

			@Override
			public String getFoo() {
				return cfoo;
			}

			@Override
			public Iterable<AdaptTest> getChildren() {
				return null;
			}
		};
		final var foo = IdGenerator.generateId();
		final var json = adapter.toJson(new AdaptTest() {
			@Override
			public String getFoo() {
				return foo;
			}

			@Override
			public Iterable<AdaptTest> getChildren() {
				return List.of(child);
			}
		});
		assertEquals(foo, json.asJsonObject().getString("foo"));
		final var adapted = adapter.fromJson(json);
		assertEquals(foo, adapted.getFoo());
		assertEquals(cfoo, adapted.getChildren().iterator().next().getFoo());
	}

	public enum AdaptEnumTest {
		FOO, BAR;
	}

	public static class AdaptClassTest {
		private String foo;
		private int barBaz;
		private AdaptEnumTest sample;
		private List<AdaptClassTest> children;

		public String getFoo() {
			return foo;
		}

		public void setFoo(String foo) {
			this.foo = foo;
		}

		public int getBarBaz() {
			return barBaz;
		}

		public void setBarBaz(int barBaz) {
			this.barBaz = barBaz;
		}

		public AdaptEnumTest getSample() {
			return sample;
		}

		public void setSample(AdaptEnumTest sample) {
			this.sample = sample;
		}

		public List<AdaptClassTest> getChildren() {
			return children;
		}

		public void setChildren(List<AdaptClassTest> children) {
			this.children = children;
		}
	}

	@Test
	public void testAdaptClass() {
		final var adapter = IuJsonAdapter.adapt(AdaptClassTest.class,
				IuJsonPropertyNameFormat.LOWER_CASE_WITH_UNDERSCORES);

		final var child = new AdaptClassTest();
		child.setFoo(IdGenerator.generateId());

		final var value = new AdaptClassTest();
		value.setFoo(IdGenerator.generateId());
		value.setBarBaz(34);
		value.setSample(AdaptEnumTest.BAR);
		value.setChildren(List.of(child));

		final var json = adapter.toJson(value).asJsonObject();
		assertFalse(json.containsKey("class"), json::toString);
		assertEquals(value.getFoo(), json.getString("foo"));
		assertEquals(34, json.getInt("bar_baz"));
		assertEquals("BAR", json.getString("sample"));
		assertEquals(child.getFoo(), json.getJsonArray("children").getJsonObject(0).getString("foo"));

		final var adapted = adapter.fromJson(json);
		assertNotSame(value, adapted);
		assertEquals(value.getFoo(), adapted.getFoo());
		assertEquals(34, adapted.getBarBaz());
		assertSame(AdaptEnumTest.BAR, adapted.getSample());
		assertEquals(child.getFoo(), adapted.getChildren().get(0).getFoo());
	}

	@Test
	public void testAdaptDoesntInterceptEnum() {
		final var adapter = IuJsonAdapter.adapt(AdaptEnumTest.class, IuJsonPropertyNameFormat.IDENTITY);
		assertEquals(IuJson.string("FOO"), adapter.toJson(AdaptEnumTest.FOO));
		assertSame(AdaptEnumTest.BAR, adapter.fromJson(IuJson.string("BAR")));
	}

	@Test
	public void testAdaptDoesntInterceptArray() {
		final var adapter = IuJsonAdapter.adapt(AdaptEnumTest[].class, IuJsonPropertyNameFormat.IDENTITY);
		final var json = IuJson.array().add("FOO").add("BAR").build();
		assertEquals(json, adapter.toJson(new AdaptEnumTest[] { AdaptEnumTest.FOO, AdaptEnumTest.BAR }));
		assertArrayEquals(new AdaptEnumTest[] { AdaptEnumTest.FOO, AdaptEnumTest.BAR }, adapter.fromJson(json));
	}

	@Test
	public void testAdaptDoesntInterceptPrimitive() {
		final var adapter = IuJsonAdapter.adapt(int.class, IuJsonPropertyNameFormat.IDENTITY);
		assertEquals(IuJson.number(34), adapter.toJson(34));
		assertEquals(34, adapter.fromJson(IuJson.number(34)));
	}

	@Test
	@SuppressWarnings("unchecked")
	public void testText() {
		final var p = mock(Function.class);
		final var adapter = IuJsonAdapter.text(p);
		adapter.fromJson(JsonValue.NULL);
		verify(p, never()).apply(any());
		assertEquals(JsonValue.NULL, adapter.toJson(null));

		final var id = IdGenerator.generateId();
		adapter.fromJson(IuJson.string(id));
		verify(p).apply(id);
		assertEquals(IuJson.string(id), adapter.toJson(id));
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testParse() {
		final var response = mock(HttpResponse.class);
		when(response.body()).thenReturn(new ByteArrayInputStream("null".getBytes()));
		assertEquals(JsonValue.NULL, IuJson.parse(response));
		assertEquals(JsonValue.NULL, IuJson.parse("null"));
	}

	@Test
	public void testToJava() {
		final var id = IdGenerator.generateId();
		assertEquals(id, IuJsonAdapter.basic().fromJson(IuJson.string(id)));
		assertEquals(34, IuJsonAdapter.<Number>basic().fromJson(IuJson.number(new BigDecimal("34"))).intValue());
		assertTrue(IuJsonAdapter.<Boolean>basic().fromJson(JsonValue.TRUE));
		assertFalse(IuJsonAdapter.<Boolean>basic().fromJson(JsonValue.FALSE));
		assertNull(IuJsonAdapter.basic().fromJson(JsonValue.NULL));
		assertNull(IuJsonAdapter.basic().fromJson(null));

		assertEquals(id,
				IuJsonAdapter.<Map<String, ?>>basic().fromJson(IuJson.object().add("id", id).build()).get("id"));
		assertEquals(id, IuJsonAdapter.<List<?>>basic().fromJson(IuJson.array().add(id).build()).get(0));
	}

	@Test
	public void testAsText() {
		final var id = IdGenerator.generateId();
		assertEquals(id, IuJsonAdapter.of(String.class).fromJson(IuJson.string(id)));
		assertNull(IuJsonAdapter.of(String.class).fromJson(JsonValue.NULL));
		assertNull(IuJsonAdapter.of(String.class).fromJson(null));

		// only a string reads as text
		for (final var other : new JsonValue[] { IuJson.number(new BigDecimal("34")), JsonValue.TRUE,
				JsonValue.FALSE, IuJson.array().add("a").build(), JsonValue.EMPTY_JSON_OBJECT })
			assertEquals("expected a string, found " + other.getValueType(), assertThrows(
					IllegalArgumentException.class, () -> IuJsonAdapter.of(String.class).fromJson(other)).getMessage());
	}

	@Test
	public void testToJson() {
		final var id = IdGenerator.generateId();
		assertEquals(IuJson.string(id), IuJsonAdapter.basic().toJson(id));
		assertEquals(IuJson.number(new BigDecimal("34")), IuJsonAdapter.basic().toJson(34));
		assertEquals(JsonValue.TRUE, IuJsonAdapter.basic().toJson(true));
		assertEquals(JsonValue.FALSE, IuJsonAdapter.basic().toJson(false));
		assertEquals(JsonValue.NULL, IuJsonAdapter.basic().toJson(null));
		assertThrows(IllegalArgumentException.class, () -> IuJsonAdapter.basic().toJson(this));
		assertSame(JsonValue.NULL, IuJsonAdapter.basic().toJson(JsonValue.NULL));
		assertInstanceOf(JsonArray.class, IuJsonAdapter.basic().toJson(IuJson.PROVIDER.createArrayBuilder()));
		assertInstanceOf(JsonObject.class, IuJsonAdapter.basic().toJson(IuJson.PROVIDER.createObjectBuilder()));
		assertEquals(id, IuJsonAdapter.basic().toJson(Map.of("id", id)).asJsonObject().getString("id"));
		assertEquals(id, IuJsonAdapter.basic().toJson(List.of(id)).asJsonArray().getString(0));
		assertEquals(id, IuJsonAdapter.basic().toJson(Stream.of(id)).asJsonArray().getString(0));
		assertEquals(id, IuJsonAdapter.basic().toJson(new String[] { id }).asJsonArray().getString(0));
		assertEquals(id, IuJsonAdapter.basic().toJson(IuIterable.iter(id)).asJsonArray().getString(0));
		assertEquals(id, IuJsonAdapter.basic().toJson(IuIterable.iter(id).iterator()).asJsonArray().getString(0));
		final var q = new ArrayDeque<>();
		q.add(id);
		assertEquals(id, IuJsonAdapter.basic().toJson(q).asJsonArray().getString(0));
		assertEquals(id, IuJsonAdapter.basic().toJson(new Enumeration<>() {
			Iterator<?> i = q.iterator();

			@Override
			public boolean hasMoreElements() {
				return i.hasNext();
			}

			@Override
			public Object nextElement() {
				return i.next();
			}
		}).asJsonArray().getString(0));
	}

	@Test
	public void testBoolean() {
		final var adapter = IuJsonAdapter.of(Boolean.class);
		assertTrue(adapter.fromJson(JsonValue.TRUE));
		assertFalse(adapter.fromJson(JsonValue.FALSE));
		for (final var other : new JsonValue[] { IuJson.string("true"), IuJson.number(1), IuJson.array().build(),
				IuJson.object().build() })
			assertThrows(IllegalArgumentException.class, () -> adapter.fromJson(other));
		assertNull(adapter.fromJson(JsonValue.NULL));
		assertNull(adapter.fromJson(null));
		assertEquals(JsonValue.TRUE, adapter.toJson(true));
		assertEquals(JsonValue.FALSE, adapter.toJson(false));
		assertEquals(JsonValue.NULL, adapter.toJson(null));

		final var primitive = IuJsonAdapter.of(boolean.class);
		assertTrue(primitive.fromJson(JsonValue.TRUE));
		assertFalse(primitive.fromJson(JsonValue.FALSE));
		assertFalse(primitive.fromJson(JsonValue.NULL));
		assertEquals(JsonValue.TRUE, primitive.toJson(true));
		assertEquals(JsonValue.FALSE, primitive.toJson(false));
	}

	@Test
	public void testNumber() {
		final var adapter = IuJsonAdapter.of(Number.class);
		final var n = new BigDecimal(Long.toString(ThreadLocalRandom.current().nextLong())
				+ Long.toString(Math.abs(ThreadLocalRandom.current().nextLong())) + '.'
				+ Long.toString(Math.abs(ThreadLocalRandom.current().nextLong())));

		assertEquals(n, adapter.fromJson(IuJson.number(n)));
		assertNull(adapter.fromJson(JsonValue.NULL));
		assertEquals(n, ((JsonNumber) adapter.toJson(n)).bigDecimalValue());
		assertEquals(JsonValue.NULL, adapter.toJson(null));
	}

	@Test
	public void testBigDecimal() {
		assertAdaptNumber(BigDecimal.class, null, this::randomBigDecimal, a -> a.bigDecimalValue(),
				BigDecimal::toString, BigDecimal.ZERO);
	}

	@Test
	public void testBigInteger() {
		assertAdaptNumber(BigInteger.class, null, this::randomBigInteger, a -> a.bigIntegerValue(),
				BigInteger::toString, BigInteger.ZERO);
	}

	@Test
	public void testByte() {
		assertAdaptNumber(Byte.class, byte.class, () -> (byte) ThreadLocalRandom.current().nextInt(),
				a -> (byte) a.intValueExact(), a -> Byte.toString(a), (byte) 0);
	}

	@Test
	public void testShort() {
		assertAdaptNumber(Short.class, short.class, () -> (short) ThreadLocalRandom.current().nextInt(),
				a -> (short) a.intValueExact(), a -> Short.toString(a), (short) 0);
	}

	@Test
	public void testInt() {
		assertAdaptNumber(Integer.class, int.class, () -> ThreadLocalRandom.current().nextInt(),
				JsonNumber::intValueExact, a -> Integer.toString(a), 0);
	}

	@Test
	public void testLong() {
		assertAdaptNumber(Long.class, long.class, () -> ThreadLocalRandom.current().nextLong(),
				JsonNumber::longValueExact, a -> Long.toString(a), 0L);
	}

	@Test
	public void testFloat() {
		assertAdaptNumber(Float.class, float.class, () -> (float) ThreadLocalRandom.current().nextDouble(),
				a -> (float) a.doubleValue(), a -> Float.toString(a), 0.0f);
	}

	@Test
	public void testDouble() {
		assertAdaptNumber(Double.class, double.class, () -> ThreadLocalRandom.current().nextDouble(),
				JsonNumber::doubleValue, a -> Double.toString(a), 0.0);
	}

	@Test
	public void testBinary() {
		// an array of bytes by default, as in JSON-B
		final var adapter = IuJsonAdapter.of(byte[].class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertEquals(JsonValue.EMPTY_JSON_ARRAY, adapter.toJson(new byte[0]));
		assertNull(adapter.fromJson(JsonValue.NULL));
		assertEquals(IuJson.parse("[1,-1]"), adapter.toJson(new byte[] { 1, -1 }));
		assertArrayEquals(new byte[] { 1, -1 }, adapter.fromJson(IuJson.parse("[1,-1]")));

		// base64 as before 7.1, by options
		final var legacy = IuJsonAdapter.adapt(byte[].class, () -> IuJsonSerializationOptions.LEGACY);
		final var data = new byte[Math.abs(ThreadLocalRandom.current().nextInt(Byte.MAX_VALUE + 1, Short.MAX_VALUE))];
		ThreadLocalRandom.current().nextBytes(data);
		final var text = IuText.base64(data);
		assertEquals(IuJson.string(text), legacy.toJson(data));
		assertArrayEquals(data, legacy.fromJson(IuJson.string(text)));
		assertEquals(IuJson.string(""), legacy.toJson(new byte[0]));

		final var url = IuJsonAdapter.adapt(byte[].class, () -> new IuJsonSerializationOptions() {
			@Override
			public String getBinaryDataStrategy() {
				return "BASE_64_URL";
			}
		});
		assertEquals(IuJson.string("-_8B"), url.toJson(new byte[] { (byte) 0xfb, (byte) 0xff, 1 }));
		assertArrayEquals(new byte[] { 1 }, url.fromJson(IuJson.string("AQ")));
	}

	@Test
	public void testUtf8Binary() {
		final var adapter = IuJsonAdapter.from(v -> IuText.utf8(((JsonString) v).getString()),
				b -> IuJson.string(IuText.utf8(b)));

		final var text = IdGenerator.generateId();
		final var data = IuText.utf8(text);
		assertEquals(IuJson.string(text), adapter.toJson(data));
		assertArrayEquals(data, adapter.fromJson(IuJson.string(text)));
	}

	@Test
	public void testCharSequence() {
		final var adapter = IuJsonAdapter.of(CharSequence.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var id = IdGenerator.generateId();
		assertEquals(IuJson.string(id), adapter.toJson(new StringBuilder(id)));
		assertEquals(id, adapter.fromJson(IuJson.string(id)));
	}

	@Test
	public void testCalendar() {
		final var adapter = IuJsonAdapter.of(Calendar.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		// in its own zone, and read in the zone written
		final var value = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
		value.set(Calendar.HOUR_OF_DAY, 12);
		final var text = IuJson.string(DateTimeFormatter.ISO_DATE_TIME
				.format(value.toInstant().atZone(ZoneId.of("America/New_York"))));
		assertTrue(text.getString().endsWith("-04:00[America/New_York]")
				|| text.getString().endsWith("-05:00[America/New_York]"), text::getString);
		assertEquals(text, adapter.toJson(value));
		final var read = adapter.fromJson(text);
		assertEquals(value.getTime(), read.getTime());
		assertEquals(value.getTimeZone().toZoneId(), read.getTimeZone().toZoneId());

		// before 7.1: as a date in UTC, read in the default zone
		final var legacy = IuJsonAdapter.adapt(Calendar.class, () -> IuJsonSerializationOptions.LEGACY);
		final var legacyText = IuJson
				.string(DateTimeFormatter.ISO_DATE_TIME.withZone(ZoneOffset.UTC).format(value.toInstant()));
		assertEquals(legacyText, legacy.toJson(value));
		assertEquals(value.getTime(), legacy.fromJson(legacyText).getTime());
		assertEquals(TimeZone.getDefault(), legacy.fromJson(legacyText).getTimeZone());
		assertNull(legacy.fromJson(JsonValue.NULL));
		assertEquals(JsonValue.NULL, legacy.toJson(null));
		assertEquals(value.getTime(), legacy.fromJson(text).getTime());
		assertEquals(value.getTime(),
				IuJsonAdapter.adapt(Calendar.class, () -> IuJsonSerializationOptions.DEFAULT).fromJson(legacyText)
						.getTime());

		// a date is midnight UTC
		value.setTimeZone(TimeZone.getTimeZone("UTC"));
		value.set(Calendar.HOUR_OF_DAY, 0);
		value.set(Calendar.MINUTE, 0);
		value.set(Calendar.SECOND, 0);
		value.set(Calendar.MILLISECOND, 0);
		final var datetext = IuJson
				.string(DateTimeFormatter.ISO_DATE.withZone(ZoneOffset.UTC).format(value.getTime().toInstant()));
		assertEquals(datetext, adapter.toJson(value));
		assertEquals(value.getTime(), adapter.fromJson(datetext).getTime());

		// reads as a GregorianCalendar, whatever the declared calendar type
		assertInstanceOf(GregorianCalendar.class, adapter.fromJson(datetext));
		assertEquals(value.getTime(), IuJsonAdapter.of(GregorianCalendar.class).fromJson(datetext).getTime());
	}

	@Test
	public void testDate() {
		final var adapter = IuJsonAdapter.of(Date.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = new Date();
		final var text = IuJson
				.string(DateTimeFormatter.ISO_DATE_TIME.withZone(ZoneOffset.UTC).format(value.toInstant()));
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
		assertTrue(text.getString().endsWith("Z"), text::getString);
	}

	@Test
	public void testDateIsUtcInAnyZone() {
		final var adapter = IuJsonAdapter.of(Date.class);
		final var defaultZone = TimeZone.getDefault();
		try {
			// east of UTC, where local midnight is the day before in UTC
			TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
			final var midnightUtc = Date.from(Instant.parse("2026-09-26T00:00:00Z"));
			assertEquals(IuJson.string("2026-09-26Z"), adapter.toJson(midnightUtc));
			assertEquals(midnightUtc, adapter.fromJson(IuJson.string("2026-09-26Z")));
			assertEquals(midnightUtc, adapter.fromJson(IuJson.string("2026-09-26")));

			final var localMidnight = Date.from(Instant.parse("2026-09-25T15:00:00Z"));
			assertEquals(IuJson.string("2026-09-25T15:00:00Z"), adapter.toJson(localMidnight));

			// a date with an offset is midnight at that offset
			assertEquals(localMidnight, adapter.fromJson(IuJson.string("2026-09-26+09:00")));
		} finally {
			TimeZone.setDefault(defaultZone);
		}
	}

	@Test
	public void testInstant() {
		final var adapter = IuJsonAdapter.of(Instant.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = Instant.now();
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testDuration() {
		final var adapter = IuJsonAdapter.of(Duration.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = Duration.ofNanos(ThreadLocalRandom.current().nextLong());
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	enum TestEnum {
		A, B, C;
	}

	@Test
	public void testEnum() {
		final var adapter = IuJsonAdapter.of(TestEnum.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = TestEnum.B;
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testLocalDate() {
		final var adapter = IuJsonAdapter.of(LocalDate.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = LocalDate.now();
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testLocalTime() {
		final var adapter = IuJsonAdapter.of(LocalTime.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = LocalTime.now();
		assertIsoAndLegacy(LocalTime.class, value, DateTimeFormatter.ISO_LOCAL_TIME);
	}

	@Test
	public void testLocalDateTime() {
		final var adapter = IuJsonAdapter.of(LocalDateTime.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = LocalDateTime.now();
		assertIsoAndLegacy(LocalDateTime.class, value, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
	}

	@Test
	public void testOffsetDateTime() {
		final var adapter = IuJsonAdapter.of(OffsetDateTime.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = OffsetDateTime.now();
		assertIsoAndLegacy(OffsetDateTime.class, value, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	@Test
	public void testOffsetTime() {
		final var adapter = IuJsonAdapter.of(OffsetTime.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = OffsetTime.now();
		assertIsoAndLegacy(OffsetTime.class, value, DateTimeFormatter.ISO_OFFSET_TIME);
	}

	@Test
	public void testPeriod() {
		final var adapter = IuJsonAdapter.of(Period.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = Period.ofDays(ThreadLocalRandom.current().nextInt());
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testZonedDateTime() {
		final var adapter = IuJsonAdapter.of(ZonedDateTime.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = ZonedDateTime.now();
		assertIsoAndLegacy(ZonedDateTime.class, value, DateTimeFormatter.ISO_ZONED_DATE_TIME);
	}

	/**
	 * Checks a date type writes by its ISO formatter by default, and by
	 * {@code toString()} before 7.1, and reads either way.
	 */
	private static <T> void assertIsoAndLegacy(Class<T> type, T value, DateTimeFormatter iso) {
		final var text = IuJson.string(iso.format((java.time.temporal.TemporalAccessor) value));
		final var legacyText = IuJson.string(value.toString());
		final var adapter = IuJsonAdapter.of(type);
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
		assertEquals(value, adapter.fromJson(legacyText));

		final var standard = IuJsonAdapter.adapt(type, () -> IuJsonSerializationOptions.DEFAULT);
		final var legacy = IuJsonAdapter.adapt(type, () -> IuJsonSerializationOptions.LEGACY);
		assertEquals(text, standard.toJson(value));
		assertEquals(legacyText, legacy.toJson(value));
		assertEquals(value, legacy.fromJson(text));
		assertEquals(value, standard.fromJson(legacyText));

		// streaming
		final var writer = new java.io.StringWriter();
		try (final var generator = IuJson.PROVIDER.createGenerator(writer)) {
			legacy.write(value, generator);
		}
		assertEquals(legacyText.toString(), writer.toString());
		try (final var parser = IuJson.PROVIDER.createParser(new java.io.StringReader(text.toString()))) {
			parser.next();
			assertEquals(value, legacy.read(parser));
		}
	}

	@Test
	public void testSimpleTimeZone() {
		final var adapter = IuJsonAdapter.of(SimpleTimeZone.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		// a fixed-offset zone round-trips by its ID
		for (final var id : new String[] { "UTC", "+05:30", "Etc/GMT+5" }) {
			final var text = IuJson.string(id);
			final var offset = ZoneId.of(id).getRules().getOffset(Instant.EPOCH).getTotalSeconds() * 1000;
			final var value = new SimpleTimeZone(offset, id);
			assertEquals(text, adapter.toJson(value));
			assertEquals(value, adapter.fromJson(text));
		}
		assertEquals(-5 * 3600000, adapter.fromJson(IuJson.string("Etc/GMT+5")).getRawOffset());

		// a zone that changes offset has rules SimpleTimeZone can't take from it
		final var dst = assertThrows(IllegalArgumentException.class,
				() -> adapter.fromJson(IuJson.string("America/New_York")));
		assertEquals(
				"SimpleTimeZone requires a fixed-offset zone; America/New_York changes offset, read it as TimeZone instead",
				dst.getMessage());
		assertThrows(IllegalArgumentException.class,
				() -> adapter.toJson(new SimpleTimeZone(-5 * 3600000, "America/New_York")));

		// nor does it write a zone whose ID doesn't carry its rules
		final var withRules = new SimpleTimeZone(0, "UTC", Calendar.MARCH, -1, Calendar.SUNDAY, 3600000,
				Calendar.OCTOBER, -1, Calendar.SUNDAY, 3600000);
		assertEquals("SimpleTimeZone UTC has rules its ID doesn't carry; write it as TimeZone instead",
				assertThrows(IllegalArgumentException.class, () -> adapter.toJson(withRules)).getMessage());
		assertThrows(IllegalArgumentException.class, () -> adapter.toJson(new SimpleTimeZone(3600000, "UTC")));
	}

	@Test
	public void testTimeZone() {
		final var adapter = IuJsonAdapter.of(TimeZone.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var id = ZoneId.systemDefault();
		final var text = IuJson.string(id.toString());
		final var value = TimeZone.getTimeZone(id);
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));

		// a fixed-offset SimpleTimeZone writes its ID too
		assertEquals(IuJson.string("UTC"), adapter.toJson(new SimpleTimeZone(0, "UTC")));
	}

	@Test
	public void testTimeZoneKeepsDaylightRules() {
		final var adapter = IuJsonAdapter.of(TimeZone.class);
		for (final var id : new String[] { "America/Indiana/Indianapolis", "America/New_York" }) {
			final var text = IuJson.string(id);
			final var read = adapter.fromJson(text);
			assertEquals(id, read.getID());
			assertTrue(read.useDaylightTime());
			final var january = Instant.parse("2026-01-15T12:00:00Z").toEpochMilli();
			final var july = Instant.parse("2026-07-15T12:00:00Z").toEpochMilli();
			assertEquals(-5 * 3600000, read.getOffset(january));
			assertEquals(-4 * 3600000, read.getOffset(july));
			assertTrue(read.hasSameRules(TimeZone.getTimeZone(id)));
			assertEquals(text, adapter.toJson(read));
		}
	}

	@Test
	public void testZoneId() {
		final var adapter = IuJsonAdapter.of(ZoneId.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = ZoneId.systemDefault();
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testZoneOffset() {
		final var adapter = IuJsonAdapter.of(ZoneOffset.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = ZoneOffset.of("+5");
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testGenericOptional() throws NoSuchFieldException {
		class A {
			@SuppressWarnings("unused")
			Optional<URI> a;
		}
		final var adapter = IuJsonAdapter.<Optional<URI>>of(A.class.getDeclaredField("a").getGenericType());
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertTrue(adapter.fromJson(JsonValue.NULL).isEmpty());

		final var value = Optional.of(randomUri());
		final var text = IuJson.string(value.get().toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testAdaptedOptional() {
		final var adapter = IuJsonAdapter.of(Optional.class, IuJsonAdapter.of(URI.class));
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertTrue(adapter.fromJson(JsonValue.NULL).isEmpty());

		final var value = Optional.of(randomUri());
		final var text = IuJson.string(value.get().toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testOptional() {
		final var adapter = IuJsonAdapter.of(Optional.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertTrue(adapter.fromJson(JsonValue.NULL).isEmpty());

		final var value = Optional.of(IdGenerator.generateId());
		final var text = IuJson.string(value.get().toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testPattern() {
		final var adapter = IuJsonAdapter.of(Pattern.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = Pattern.compile("^$");
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value.toString(), adapter.fromJson(text).toString());
	}

	@Test
	public void testURL() throws MalformedURLException {
		final var adapter = IuJsonAdapter.of(URL.class);
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var value = randomUrl();
		final var text = IuJson.string(value.toString());
		assertEquals(text, adapter.toJson(value));
		assertEquals(value, adapter.fromJson(text));
	}

	@Test
	public void testArray() throws MalformedURLException {
		assertArray(IuJsonAdapter.of(URL[].class), IuJsonAdapter.of(URL.class), a -> a.toArray(URL[]::new),
				this::randomUrl);
	}

	@Test
	public void testAdaptedArray() throws MalformedURLException {
		class Name implements CharSequence {
			final String name;

			private Name(String name) {
				this.name = name;
			}

			@Override
			public int length() {
				return name.length();
			}

			@Override
			public char charAt(int index) {
				return name.charAt(index);
			}

			@Override
			public CharSequence subSequence(int start, int end) {
				return name.subSequence(start, end);
			}

			@Override
			public int hashCode() {
				return IuObject.hashCode(name);
			}

			@Override
			public boolean equals(Object obj) {
				if (!IuObject.typeCheck(this, obj))
					return false;
				Name other = (Name) obj;
				return Objects.equals(name, other.name);
			}
		}
		final var json = IuJsonAdapter.from(a -> new Name(((JsonString) a).getString()), a -> IuJson.string(a.name));
		assertArray(IuJsonAdapter.of(Name[].class, json), json, a -> a.toArray(Name[]::new),
				() -> new Name(IdGenerator.generateId()));
	}

	@Test
	public void testGenericArray() throws NoSuchFieldException {
		class A<B extends Number> {
			@SuppressWarnings("unused")
			B[] c;
		}
		final var type = A.class.getDeclaredField("c").getGenericType();
		final var adapter = IuJsonAdapter.<Number[]>of(type);
		IuJsonAdapter.<Number[]>of(type); // covers generic array type cache
		assertArray(adapter, IuJsonAdapter.of(Number.class), a -> a.toArray(Number[]::new), this::randomBigDecimal);
	}

	@Test
	public void testGenericList() throws NoSuchFieldException {
		class A {
			@SuppressWarnings("unused")
			List<URI> c;
		}
		assertArray(IuJsonAdapter.<List<URI>>of(A.class.getDeclaredField("c").getGenericType()),
				IuJsonAdapter.of(URI.class), ArrayList::new, this::randomUri);
	}

	@Test
	public void testAdaptedList() {
		assertArray(IuJsonAdapter.of(List.class, IuJsonAdapter.of(URI.class)), IuJsonAdapter.of(URI.class),
				ArrayList::new, this::randomUri);
	}

	@Test
	public void testList() {
		assertStringArray(IuJsonAdapter.<ArrayList<String>>of(ArrayList.class), ArrayList::new);
	}

	@Test
	public void testGenericQueue() throws NoSuchFieldException {
		class A {
			@SuppressWarnings("unused")
			Collection<URI> c;
		}
		assertArray(IuJsonAdapter.<Collection<URI>>of(A.class.getDeclaredField("c").getGenericType()),
				IuJsonAdapter.of(URI.class), a -> a, this::randomUri);
	}

	@Test
	public void testWildcardQueue() throws NoSuchFieldException {
		class A {
			@SuppressWarnings("unused")
			Collection<? extends Number> c;
		}
		assertArray(IuJsonAdapter.<Collection<? extends Number>>of(A.class.getDeclaredField("c").getGenericType()),
				IuJsonAdapter.of(Number.class), a -> a, this::randomBigDecimal);
	}

	@Test
	public void testAdaptedQueue() {
		assertArray(IuJsonAdapter.<Queue<URI>>of(Queue.class, IuJsonAdapter.of(URI.class)), IuJsonAdapter.of(URI.class),
				a -> a, this::randomUri);
	}

	@Test
	public void testDeque() {
		assertStringArray(IuJsonAdapter.<Deque<String>>of(Deque.class), a -> a);
	}

	@Test
	public void testArrayDeque() {
		assertStringArray(IuJsonAdapter.<ArrayDeque<String>>of(ArrayDeque.class), a -> a);
	}

	@Test
	public void testIterable() {
		assertStringArray(IuJsonAdapter.<Iterable<String>>of(Iterable.class), a -> a);
	}

	@Test
	public void testSet() {
		assertStringArray(IuJsonAdapter.<Set<String>>of(Set.class), HashSet::new);
	}

	@Test
	public void testLinkedHashSet() {
		assertStringArray(IuJsonAdapter.<LinkedHashSet<String>>of(LinkedHashSet.class), LinkedHashSet::new);
	}

	@Test
	public void testHashSet() {
		assertStringArray(IuJsonAdapter.<HashSet<String>>of(HashSet.class), HashSet::new);
	}

	@Test
	public void testSortedSet() {
		assertStringArray(IuJsonAdapter.<SortedSet<String>>of(SortedSet.class), TreeSet::new);
	}

	@Test
	public void testNavigableSet() {
		assertStringArray(IuJsonAdapter.<NavigableSet<String>>of(NavigableSet.class), TreeSet::new);
	}

	@Test
	public void testTreeSet() {
		assertStringArray(IuJsonAdapter.<TreeSet<String>>of(TreeSet.class), TreeSet::new);
	}

	@Test
	public void testStream() {
		assertStringArray(IuJsonAdapter.<Stream<String>>of(Stream.class), ArrayDeque::stream);
	}

	@Test
	public void testIterator() {
		assertStringArray(IuJsonAdapter.<Iterator<String>>of(Iterator.class), ArrayDeque::iterator);
	}

	@Test
	public void testEnumeration() {
		assertStringArray(IuJsonAdapter.<Enumeration<String>>of(Enumeration.class), q -> new IuEnumerableQueue<>(q));
	}

	@Test
	public void testGenericMap() throws NoSuchFieldException {
		class A {
			@SuppressWarnings("unused")
			Map<String, URI> m;
		}
		assertMap(IuJsonAdapter.of(A.class.getDeclaredField("m").getGenericType()), LinkedHashMap::new,
				this::randomUri);
	}

	@Test
	public void testGenericNestedMap() throws NoSuchFieldException {
		class A {
			@SuppressWarnings("unused")
			Map<String, Set<URI>> m;
		}
		final var adapter = IuJsonAdapter
				.<Map<String, Set<URI>>>of(A.class.getDeclaredField("m").getGenericType());

		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final Map<String, Set<URI>> m = new LinkedHashMap<>();
		final var o = IuJson.object();
		final var l = ThreadLocalRandom.current().nextInt(Byte.MAX_VALUE, Short.MAX_VALUE);
		for (var i = 0; i < l; i++) {
			final var k = IdGenerator.generateId();
			final var u = Set.of(randomUri(), randomUri());
			m.put(k, u);

			final var a = IuJson.array();
			for (final var uri : u)
				a.add(uri.toString());
			o.add(k, a.build());
		}
		final var object = o.build();

		assertEquals(object, adapter.toJson(m));
		assertEquals(m, adapter.fromJson(object));
	}

	@Test
	public void testRawMap() throws NoSuchFieldException {
		assertMap(IuJsonAdapter.of(Map.class), LinkedHashMap::new, IdGenerator::generateId);
	}

	@Test
	public void testAdaptedMap() {
		assertMap(IuJsonAdapter.of(LinkedHashMap.class, IuJsonAdapter.of(URI.class)), LinkedHashMap::new,
				this::randomUri);
	}

	@Test
	public void testHashMap() {
		assertStringMap(HashMap.class, HashMap::new);
	}

	@Test
	public void testSortedMap() {
		assertStringMap(SortedMap.class, TreeMap::new);
	}

	@Test
	public void testNavigableMap() {
		assertStringMap(NavigableMap.class, TreeMap::new);
	}

	@Test
	public void testTreeMap() {
		assertStringMap(TreeMap.class, TreeMap::new);
	}

	@Test
	public void testProperties() {
		assertStringMap(Properties.class, Properties::new);
	}

	@Test
	public void testSingleIsNotAnArray() {
		final var s = IuJson.string(IdGenerator.generateId());
		assertEquals("expected an array, found STRING",
				assertThrows(IllegalArgumentException.class, () -> IuJsonAdapter.of(Set.class).fromJson(s))
						.getMessage());
	}

	@Test
	public void testNullAsArray() {
		assertNull(IuJsonAdapter.of(Set.class).fromJson(null));
	}

	private <T extends Number> void assertAdaptNumber(Class<T> c, Class<?> pc, Supplier<T> rand,
			Function<JsonNumber, T> fromJson, Function<T, String> toString, T def) {
		final var adapter = IuJsonAdapter.of(c);
		assertNull(adapter.fromJson(JsonValue.NULL));
		assertEquals(JsonValue.NULL, adapter.toJson(null));

		final var n = rand.get();
		assertEquals(n, adapter.fromJson(IuJson.number(n)));
		final var text = IuJson.string(toString.apply(n));
		assertThrows(IllegalArgumentException.class, () -> adapter.fromJson(text));
		assertEquals(n, fromJson.apply((JsonNumber) adapter.toJson(n)));

		if (pc == null)
			return;

		final var primitive = IuJsonAdapter.<T>of(pc);
		assertEquals(def, primitive.fromJson(JsonValue.NULL));
		assertEquals(def, primitive.fromJson(null));
		assertEquals(n, primitive.fromJson(IuJson.number(n)));
		assertThrows(IllegalArgumentException.class, () -> primitive.fromJson(text));
		assertEquals(n, fromJson.apply((JsonNumber) primitive.toJson(n)));
	}

	private URI randomUri() {
		return URI.create("test://" + IdGenerator.generateId());
	}

	private URL randomUrl() {
		return IuException.unchecked(() -> URI.create("http://localhost/" + IdGenerator.generateId()).toURL());
	}

	private int randomLength() {
		return Math.abs(ThreadLocalRandom.current().nextInt(Byte.MAX_VALUE + 1, Short.MAX_VALUE));
	}

	private BigInteger randomBigInteger() {
		final var data = new byte[randomLength()];
		ThreadLocalRandom.current().nextBytes(data);
		return new BigInteger(1, data);
	}

	private BigDecimal randomBigDecimal() {
		return new BigDecimal(randomBigInteger(), ThreadLocalRandom.current().nextInt());
	}

	private <A> void assertStringArray(IuJsonAdapter<A> adapter, Function<ArrayDeque<String>, A> factory) {
		assertArray(adapter, IuJsonAdapter.of(String.class), factory, IdGenerator::generateId);
	}

	private <A, I> void assertArray(IuJsonAdapter<A> adapter, IuJsonAdapter<I> itemAdapter,
			Function<ArrayDeque<I>, A> factory, Supplier<I> itemFactory) {
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var controlArrayBuilder = IuJson.array();
		final var controlElements = new HashSet<JsonValue>();
		final var controlValues = new ArrayDeque<I>();
		final var l = ThreadLocalRandom.current().nextInt(Byte.MAX_VALUE, Short.MAX_VALUE);
		for (var i = 0; i < l; i++) {
			final var item = itemFactory.get();
			controlValues.offer(item);

			final var jsonItem = itemAdapter.toJson(item);
			controlArrayBuilder.add(jsonItem);
			controlElements.add(jsonItem);
		}

		final var controlArray = controlArrayBuilder.build();
		final var arrayToCheck = adapter.toJson(factory.apply(controlValues)).asJsonArray();
		assertEquals(controlArray.size(), arrayToCheck.size());
		assertTrue(controlElements.containsAll(arrayToCheck));

		final var a = factory.apply(controlValues);
		final var b = adapter.fromJson(controlArray);
		if (b instanceof Iterator)
			assertTrue(IuIterable.remaindersAreEqual((Iterator<?>) a, (Iterator<?>) b));
		else if (b instanceof Enumeration)
			assertTrue(IuIterable.remaindersAreEqual(((Enumeration<?>) a).asIterator(),
					((Enumeration<?>) b).asIterator()));
		else if (b instanceof Stream)
			assertTrue(IuIterable.remaindersAreEqual(((Stream<?>) a).iterator(), ((Stream<?>) b).iterator()));
		else if (b instanceof Spliterator)
			assertTrue(IuIterable.remaindersAreEqual(Spliterators.iterator((Spliterator<?>) a),
					Spliterators.iterator((Spliterator<?>) a)));
		else if (b instanceof Queue)
			assertTrue(IuIterable.remaindersAreEqual(((Queue<?>) a).iterator(), ((Queue<?>) b).iterator()));
		else
			assertTrue(IuObject.equals(a, b));
	}

	@SuppressWarnings({ "rawtypes", "unchecked" })
	private void assertStringMap(Class c, Supplier s) {
		assertMap(IuJsonAdapter.of(c, IuJsonAdapter.of(String.class)), s, IdGenerator::generateId);
	}

	@SuppressWarnings({ "rawtypes", "unchecked" })
	private void assertMap(IuJsonAdapter adapter, Supplier s, Supplier f) {
		assertEquals(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));

		final var o = IuJson.object();
		final var m = (Map) s.get();
		final var l = ThreadLocalRandom.current().nextInt(Byte.MAX_VALUE, Short.MAX_VALUE);
		for (var i = 0; i < l; i++) {
			final var k = IdGenerator.generateId();
			final var u = f.get();
			m.put(k, u);
			o.add(k, u.toString());
		}
		final var object = o.build();

		assertEquals(object, adapter.toJson(m));
		assertEquals(m, adapter.fromJson(object));
	}

	public static class NestingBean {
		public BeanClass getNested() {
			return new BeanClass();
		}

		public List<BeanClass> getList() {
			return List.of(new BeanClass());
		}

		public Map<String, BeanClass> getMap() {
			return Map.of("k", new BeanClass());
		}
	}

	public static class NullNestingBean {
		public BeanClass getNested() {
			return null;
		}
	}

	@Test
	public void testFromJavaBeansOmitsNullPropertiesByDefault() {
		final var adapter = IuJsonAdapter.from(BeanClass.class, IuJsonPropertyNameFormat.IDENTITY, IuJsonAdapter::of);
		assertEquals(IuJson.object().build(), adapter.toJson(new BeanClass()));
	}

	@Test
	public void testFromJavaBeansIncludesNullProperties() {
		final var adapter = IuJsonAdapter.from(BeanClass.class, () -> IuJsonSerializationOptions.INCLUDE_NULLS,
				IuJsonAdapter::of);
		assertEquals(IuJson.object().addNull("id").build(), adapter.toJson(new BeanClass()));

		// an explicitly null property is a defined value, so it converts back
		assertNull(adapter.fromJson(adapter.toJson(new BeanClass())).getId());
	}

	@Test
	public void testFromJavaBeansObservesOptionsChangeWithoutBeingRecreated() {
		final var options = new IuJsonSerializationOptions[] { IuJsonSerializationOptions.DEFAULT };
		final var adapter = IuJsonAdapter.from(BeanClass.class, () -> options[0], IuJsonAdapter::of);
		final var value = new BeanClass();

		assertEquals(IuJson.object().build(), adapter.toJson(value));

		options[0] = IuJsonSerializationOptions.INCLUDE_NULLS;
		assertEquals(IuJson.object().addNull("id").build(), adapter.toJson(value));

		options[0] = IuJsonSerializationOptions.DEFAULT;
		assertEquals(IuJson.object().build(), adapter.toJson(value));
	}

	@Test
	public void testAdaptOmitsNestedNullPropertiesByDefault() {
		final var adapter = IuJsonAdapter.adapt(NestingBean.class, IuJsonPropertyNameFormat.IDENTITY);
		assertEquals(IuJson.object() //
				.add("nested", IuJson.object()) //
				.add("list", IuJson.array().add(IuJson.object())) //
				.add("map", IuJson.object().add("k", IuJson.object())) //
				.build(), adapter.toJson(new NestingBean()));
	}

	@Test
	public void testAdaptIncludesNestedNullProperties() {
		final Supplier<IuJsonSerializationOptions> options = () -> IuJsonSerializationOptions.INCLUDE_NULLS;
		final var adapter = IuJsonAdapter.adapt(NestingBean.class, options);
		assertEquals(IuJson.object() //
				.add("nested", IuJson.object().addNull("id")) //
				.add("list", IuJson.array().add(IuJson.object().addNull("id"))) //
				.add("map", IuJson.object().add("k", IuJson.object().addNull("id"))) //
				.build(), adapter.toJson(new NestingBean()));
	}

	@Test
	public void testAdaptIncludesNullBusinessObjectPropertyAsNull() {
		final var adapter = IuJsonAdapter.adapt(NullNestingBean.class,
				(Supplier<IuJsonSerializationOptions>) () -> IuJsonSerializationOptions.INCLUDE_NULLS);

		// a null business object is null, not an object of all-null properties
		assertEquals(IuJson.object().addNull("nested").build(), adapter.toJson(new NullNestingBean()));
	}

	@Test
	public void testAdaptTypeWithOptionsHandlesSimpleTypes() {
		final Supplier<IuJsonSerializationOptions> options = () -> IuJsonSerializationOptions.INCLUDE_NULLS;
		assertEquals(IuJson.number(34), IuJsonAdapter.adapt(int.class, options).toJson(34));
		assertEquals(IuJson.string("foo"), IuJsonAdapter.adapt(String.class, options).toJson("foo"));
	}

	public static class DefaultedBean {
		private String id = "assigned by constructor";

		public String getId() {
			return id;
		}

		public void setId(String id) {
			this.id = id;
		}
	}

	@Test
	public void testExplicitNullOverwritesConstructorAssignedValue() {
		final var adapter = IuJsonAdapter.from(DefaultedBean.class, IuJsonPropertyNameFormat.IDENTITY,
				IuJsonAdapter::of);

		// an undefined property leaves the constructor-assigned value intact
		assertEquals("assigned by constructor", adapter.fromJson(IuJson.object().build()).getId());

		// an explicitly null property is a defined value, so it is applied; this is
		// why including nulls is an egress format rather than a round-trip format
		assertNull(adapter.fromJson(IuJson.object().addNull("id").build()).getId());
	}


	public enum LabeledEnum {
		ACTIVE("Active"), INACTIVE("Inactive");

		private final String displayLabel;

		private LabeledEnum(String displayLabel) {
			this.displayLabel = displayLabel;
		}

		public String getDisplayLabel() {
			return displayLabel;
		}

		public String getDescription() {
			return null;
		}
	}

	public enum NamedEnum {
		A, B;

		public String getName() {
			return "declared";
		}
	}

	public enum BodiedEnum {
		A {
			@Override
			public String getDisplayLabel() {
				return "first";
			}
		},
		B {
			@Override
			public String getDisplayLabel() {
				return "second";
			}
		};

		public abstract String getDisplayLabel();
	}

	public static class EnumHolder {
		private LabeledEnum status;
		private List<LabeledEnum> history;

		public LabeledEnum getStatus() {
			return status;
		}

		public void setStatus(LabeledEnum status) {
			this.status = status;
		}

		public List<LabeledEnum> getHistory() {
			return history;
		}

		public void setHistory(List<LabeledEnum> history) {
			this.history = history;
		}
	}

	private static JsonObject labeled(String name, String displayLabel) {
		return IuJson.object().add("name", name).add("displayLabel", displayLabel).build();
	}

	@Test
	public void testEnumFromNullReference() {
		// distinct from JsonValue.NULL, which testEnum covers
		assertNull(IuJsonAdapter.of(TestEnum.class).fromJson(null));
	}

	@Test
	public void testEnumFromObject() {
		// converting from JSON has no options to read, so both forms are accepted
		// whatever the options say
		assertSame(TestEnum.B, IuJsonAdapter.of(TestEnum.class).fromJson(IuJson.object().add("name", "B").build()));
	}

	@Test
	public void testEnumFromObjectIgnoresOtherProperties() {
		assertSame(TestEnum.C, IuJsonAdapter.of(TestEnum.class)
				.fromJson(IuJson.object().add("name", "C").add("displayLabel", IdGenerator.generateId()).build()));
	}

	@Test
	public void testEnumFromObjectRequiresName() {
		final var adapter = IuJsonAdapter.of(TestEnum.class);
		final var object = IuJson.object().add("other", IdGenerator.generateId()).build();
		assertEquals("name", assertThrows(NullPointerException.class, () -> adapter.fromJson(object)).getMessage());
	}

	@Test
	public void testEnumAdapterIsCachedByType() {
		assertSame(IuJsonAdapter.of(TestEnum.class), IuJsonAdapter.of(TestEnum.class));
	}

	@Test
	public void testParsingAdapterIsCachedByType() {
		assertSame(IuJsonAdapter.of(Duration.class), IuJsonAdapter.of(Duration.class));
	}

	@Test
	public void testAdaptEnumAsObject() {
		final var adapter = IuJsonAdapter.adapt(LabeledEnum.class, () -> IuJsonSerializationOptions.ENUM_AS_OBJECT);

		final var json = adapter.toJson(LabeledEnum.ACTIVE).asJsonObject();
		assertEquals(labeled("ACTIVE", "Active"), json);

		// name is written first, and declaringClass, inherited from Enum, is not
		// written at all
		assertEquals("name", json.keySet().iterator().next());
		assertFalse(json.containsKey("declaringClass"));

		assertSame(LabeledEnum.ACTIVE, adapter.fromJson(json));
	}

	@Test
	public void testAdaptEnumAsObjectNullConvention() {
		final var adapter = IuJsonAdapter.adapt(LabeledEnum.class, () -> IuJsonSerializationOptions.ENUM_AS_OBJECT);
		assertSame(JsonValue.NULL, adapter.toJson(null));
		assertNull(adapter.fromJson(JsonValue.NULL));
		assertNull(adapter.fromJson(null));
	}

	@Test
	public void testAdaptEnumAsObjectFormatsTheNameProperty() {
		final var snakeCase = IuJsonAdapter.adapt(LabeledEnum.class, () -> IuJsonSerializationOptions
				.of(IuJsonPropertyNameFormat.LOWER_CASE_WITH_UNDERSCORES, false, true));
		final var snakeCaseJson = snakeCase.toJson(LabeledEnum.ACTIVE).asJsonObject();
		assertEquals(IuJson.object().add("name", "ACTIVE").add("display_label", "Active").build(), snakeCaseJson);
		assertSame(LabeledEnum.ACTIVE, snakeCase.fromJson(snakeCaseJson));

		final var upperCase = IuJsonAdapter.adapt(LabeledEnum.class, () -> IuJsonSerializationOptions
				.of(IuJsonPropertyNameFormat.UPPER_CASE_WITH_UNDERSCORES, false, true));
		final var upperCaseJson = upperCase.toJson(LabeledEnum.ACTIVE).asJsonObject();
		assertEquals(IuJson.object().add("NAME", "ACTIVE").add("DISPLAY_LABEL", "Active").build(), upperCaseJson);

		// converting from JSON checks every format, since it has no options to read
		assertSame(LabeledEnum.ACTIVE, upperCase.fromJson(upperCaseJson));
	}

	@Test
	public void testAdaptEnumAsObjectIncludesNullProperties() {
		final var adapter = IuJsonAdapter.adapt(LabeledEnum.class,
				() -> IuJsonSerializationOptions.of(IuJsonPropertyNameFormat.IDENTITY, true, true));
		assertEquals(
				IuJson.object().add("name", "ACTIVE").add("displayLabel", "Active").addNull("description").build(),
				adapter.toJson(LabeledEnum.ACTIVE));
	}

	@Test
	public void testAdaptEnumAsObjectDeclaredNamePropertyWins() {
		final var adapter = IuJsonAdapter.adapt(NamedEnum.class, () -> IuJsonSerializationOptions.ENUM_AS_OBJECT);
		final var json = adapter.toJson(NamedEnum.A).asJsonObject();
		assertEquals(IuJson.object().add("name", "declared").build(), json);

		// which is only sound when the declared property answers the constant name
		assertThrows(IllegalArgumentException.class, () -> adapter.fromJson(json));
	}

	@Test
	public void testAdaptEnumAsObjectWithAConstantBody() {
		final var adapter = IuJsonAdapter.adapt(BodiedEnum.class, () -> IuJsonSerializationOptions.ENUM_AS_OBJECT);

		// introspection uses the enum type, so every constant has the same shape,
		// and a property a constant overrides answers the override
		assertEquals(labeled("A", "first"), adapter.toJson(BodiedEnum.A).asJsonObject());
		assertEquals(labeled("B", "second"), adapter.toJson(BodiedEnum.B).asJsonObject());
		assertSame(BodiedEnum.B, adapter.fromJson(adapter.toJson(BodiedEnum.B)));
	}

	@Test
	public void testAdaptEnumAsObjectAppliesToNestedValues() {
		final var adapter = IuJsonAdapter.adapt(EnumHolder.class, () -> IuJsonSerializationOptions.ENUM_AS_OBJECT);

		final var value = new EnumHolder();
		value.setStatus(LabeledEnum.ACTIVE);
		value.setHistory(List.of(LabeledEnum.INACTIVE));

		final var json = adapter.toJson(value).asJsonObject();
		assertEquals(IuJson.object() //
				.add("status", labeled("ACTIVE", "Active")) //
				.add("history", IuJson.array().add(labeled("INACTIVE", "Inactive"))) //
				.build(), json);

		final var fromJson = adapter.fromJson(json);
		assertSame(LabeledEnum.ACTIVE, fromJson.getStatus());
		assertSame(LabeledEnum.INACTIVE, fromJson.getHistory().get(0));
	}

	@Test
	public void testAdaptEnumObservesOptionsChangeWithoutBeingRecreated() {
		final var options = new IuJsonSerializationOptions[] { IuJsonSerializationOptions.DEFAULT };
		final var adapter = IuJsonAdapter.adapt(LabeledEnum.class, () -> options[0]);

		assertEquals(IuJson.string("ACTIVE"), adapter.toJson(LabeledEnum.ACTIVE));

		options[0] = IuJsonSerializationOptions.ENUM_AS_OBJECT;
		assertEquals(labeled("ACTIVE", "Active"), adapter.toJson(LabeledEnum.ACTIVE));
	}

}
