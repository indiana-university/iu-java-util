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
package iu.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Type;
import java.util.Set;

import org.junit.jupiter.api.Test;

import edu.iu.type.IuType;
import edu.iu.type.testresources.InterceptorSupport;
import edu.iu.type.testresources.inherit.OverridesResourceSetter;
import edu.iu.type.testresources.inherit.ResourceHolderA;
import edu.iu.type.testresources.override.PackageBase;
import edu.iu.type.testresources.override.SamePackageSub;
import edu.iu.type.testresources.override.other.OtherPackageSub;
import edu.iu.type.testresources.override.other.OtherPackageSubSub;
import edu.iu.type.testresources.override.other.TransitiveSub;

@SuppressWarnings("javadoc")
public class TypeUtilsTest {

	@SuppressWarnings("unused")
	@Test
	public void testGetContext() throws Exception {
		class C {
			Object a;

			void b(Object c) {
			}
		}
		assertSame(C.class.getClassLoader(), TypeUtils.getContext(C.class));
		assertSame(C.class.getClassLoader(), TypeUtils.getContext(C.class.getDeclaredField("a")));
		assertSame(C.class.getClassLoader(), TypeUtils.getContext(C.class.getDeclaredMethod("b", Object.class)));
		assertSame(C.class.getClassLoader(),
				TypeUtils.getContext(C.class.getDeclaredMethod("b", Object.class).getParameters()[0]));

		final var ae = mock(AnnotatedElement.class);
		assertThrows(UnsupportedOperationException.class, () -> TypeUtils.getContext(ae));
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testReferTo() {
		class A {
		}
		class B {
		}
		final var type = mock(Type.class);
		final var referrerType = mock(IuType.class);
		when(referrerType.erasedClass()).thenReturn(B.class);
		try (final var mockTypeFactory = mockStatic(TypeFactory.class)) {
			mockTypeFactory.when(() -> TypeFactory.getErasedClass(type)).thenReturn(A.class);
			assertThrows(IllegalArgumentException.class,
					() -> TypeUtils.referTo(referrerType, Set.of(), type));
		}
	}

	@Test
	public void testIsOverriddenAccess() throws Exception {
		final var hook = PackageBase.class.getDeclaredMethod("hook");
		// package-private: same package only, or transitively through it
		assertTrue(TypeUtils.isOverridden(hook, SamePackageSub.class));
		assertFalse(TypeUtils.isOverridden(hook, OtherPackageSub.class));
		assertFalse(TypeUtils.isOverridden(hook, OtherPackageSubSub.class));
		assertTrue(TypeUtils.isOverridden(hook, TransitiveSub.class));

		// public and protected: from any package
		assertTrue(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("open"), OtherPackageSub.class));
		assertTrue(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("prot"), OtherPackageSubSub.class));
		assertFalse(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("open"), SamePackageSub.class));

		// private and static: neither overridden nor overriding
		assertFalse(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("secret"), OtherPackageSub.class));
		assertFalse(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("util"), OtherPackageSub.class));
		assertFalse(
				TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("becomesStatic"), OtherPackageSub.class));
		assertFalse(
				TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("becomesPrivate"), OtherPackageSub.class));
	}

	@Test
	public void testIsOverriddenHierarchy() throws Exception {
		final var open = PackageBase.class.getDeclaredMethod("open");
		assertFalse(TypeUtils.isOverridden(open, PackageBase.class));
		assertFalse(TypeUtils.isOverridden(OtherPackageSub.class.getDeclaredMethod("open"), PackageBase.class));
		assertFalse(TypeUtils.isOverridden(open, String.class));

		// declared by an interface: examines superclasses only
		assertTrue(TypeUtils.isOverridden(Runnable.class.getMethod("run"), Thread.class));
		assertFalse(TypeUtils.isOverridden(InterceptorSupport.WithDefault.class.getMethod("value"),
				InterceptorSupport.ImplementsDefault.class));
	}

	@Test
	public void testIsOverriddenBridges() throws Exception {
		// generic bridge compareTo(Object) forwards to compareTo(String)
		assertTrue(TypeUtils.isOverridden(Comparable.class.getMethod("compareTo", Object.class), String.class));

		// visibility bridge forwards to the inherited setter
		final var holder = Class.forName("edu.iu.type.testresources.inherit.AbstractResourceHolder");
		final var setProp = holder.getDeclaredMethod("setProp", Object.class);
		assertTrue(ResourceHolderA.class.getDeclaredMethod("setProp", Object.class).isBridge());
		assertFalse(TypeUtils.isOverridden(setProp, ResourceHolderA.class));
		assertTrue(TypeUtils.isOverridden(setProp, OverridesResourceSetter.class));
	}

	@Test
	public void testIsOverriddenRequiresSameClassLoader() throws Exception {
		final var name = SamePackageSub.class.getName();
		final byte[] bytes;
		try (final var in = SamePackageSub.class.getResourceAsStream('/' + name.replace('.', '/') + ".class")) {
			bytes = in.readAllBytes();
		}
		final var loader = new ClassLoader(getClass().getClassLoader()) {
			Class<?> define() {
				return defineClass(name, bytes, 0, bytes.length);
			}
		};
		final var copy = loader.define();
		assertEquals(PackageBase.class.getPackageName(), copy.getPackageName());
		assertSame(PackageBase.class, copy.getSuperclass());
		assertFalse(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("hook"), copy));
	}

}
