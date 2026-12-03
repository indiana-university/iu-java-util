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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.iu.type.IuType;
import edu.iu.type.testresources.LifecycleSupport;
import edu.iu.type.testresources.LifecycleSupport.Bottom;
import edu.iu.type.testresources.LifecycleSupport.Middle;
import edu.iu.type.testresources.LifecycleSupport.Top;
import edu.iu.type.testresources.override.PackageBase;
import edu.iu.type.testresources.override.SamePackageSub;
import edu.iu.type.testresources.override.other.OtherPackageSub;
import edu.iu.type.testresources.override.other.OtherPackageSubSub;
import edu.iu.type.testresources.override.other.TransitiveSub;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Covers which inherited methods are members of a type, per JLS 8.4.8, and the
 * order of lifecycle callbacks.
 */
@SuppressWarnings("javadoc")
public class MemberRulesTest extends IuTypeTestCase {

	@BeforeEach
	public void setup() {
		LifecycleSupport.LOG.clear();
		PackageBase.LOG.clear();
	}

	private static List<String> methods(Class<?> type, String name) {
		final List<String> methods = new ArrayList<>();
		for (final var method : TypeFactory.resolveRawClass(type).methods())
			if (method.name().equals(name))
				methods.add(method.annotatedElement.getDeclaringClass().getSimpleName());
		return methods;
	}

	private static List<String> names(Iterable<? extends MethodFacade<?, ?>> methods) {
		final List<String> names = new ArrayList<>();
		for (final var method : methods)
			names.add(method.annotatedElement.getDeclaringClass().getSimpleName() + "." + method.name());
		return names;
	}

	@Test
	public void testPrivateMethodsOfferedOnce() {
		final Set<Method> seen = new HashSet<>();
		for (final var method : TypeFactory.resolveRawClass(Bottom.class).methods())
			assertTrue(seen.add(method.annotatedElement), () -> "duplicate " + method);
		final var destroy = methods(Bottom.class, "destroy");
		destroy.sort(null);
		assertEquals(List.of("Bottom", "Middle", "Top"), destroy);
	}

	@Test
	public void testInterfacePrivateAndStaticMethodsAreNotMembers() {
		assertEquals(List.of(), methods(Top.class, "hidden"));
		assertEquals(List.of(), methods(Top.class, "utility"));
		assertEquals(List.of("Callbacks"), methods(LifecycleSupport.Callbacks.class, "hidden"));
		assertEquals(List.of("Callbacks"), methods(Top.class, "interfaceDestroy"));
	}

	@Test
	public void testLifecycleOrder() throws Exception {
		final var type = TypeFactory.resolveRawClass(Bottom.class);
		assertEquals(List.of("Top.init", "Middle.init", "Bottom.init"), names(type.lifecycleMethods(PostConstruct.class)));
		assertEquals(List.of("Top.destroy", "Middle.destroy", "Bottom.destroy"),
				names(type.lifecycleMethods(PreDestroy.class)));

		final var bottom = new Bottom();
		type.postConstruct(bottom);
		assertEquals(List.of("top init", "middle init", "bottom init"), LifecycleSupport.LOG);

		LifecycleSupport.LOG.clear();
		IuType.of(Bottom.class).destroy(bottom);
		assertEquals(List.of("top destroy", "middle destroy", "bottom destroy"), LifecycleSupport.LOG);
	}

	@Test
	public void testOverriddenLifecycleCallbackNotInvoked() throws Exception {
		LifecycleSupport.LOG.clear();
		IuType.of(Middle.class).destroy(new Middle());
		assertEquals(List.of("top destroy", "middle destroy"), LifecycleSupport.LOG);

		LifecycleSupport.LOG.clear();
		IuType.of(Top.class).destroy(new Top());
		// order within a class follows reflection, which is unspecified
		LifecycleSupport.LOG.sort(null);
		assertEquals(List.of("top destroy", "top overridden"), LifecycleSupport.LOG);
	}

	@Test
	public void testPackagePrivateNotOverriddenFromAnotherPackage() {
		assertEquals(List.of("OtherPackageSub", "PackageBase"), methods(OtherPackageSub.class, "hook"));
		assertEquals(List.of("OtherPackageSub"), methods(OtherPackageSub.class, "open"));
		assertEquals(List.of("OtherPackageSub"), methods(OtherPackageSub.class, "prot"));
		assertEquals(List.of("OtherPackageSub", "PackageBase"), methods(OtherPackageSub.class, "becomesStatic"));
		assertEquals(List.of("OtherPackageSub", "PackageBase"), methods(OtherPackageSub.class, "becomesPrivate"));
		assertEquals(List.of("PackageBase"), methods(OtherPackageSub.class, "secret"));
		assertEquals(List.of("PackageBase"), methods(OtherPackageSub.class, "util"));

		final var inherited = methods(OtherPackageSubSub.class, "hook");
		inherited.sort(null);
		assertEquals(List.of("OtherPackageSub", "PackageBase"), inherited);
		assertEquals(List.of("OtherPackageSubSub", "OtherPackageSub"), methods(OtherPackageSubSub.class, "open"));
	}

	@Test
	public void testPackagePrivateOverriddenInSamePackage() {
		assertEquals(List.of("SamePackageSub"), methods(SamePackageSub.class, "hook"));
		assertEquals(List.of("TransitiveSub"), methods(TransitiveSub.class, "hook"));
	}

	@Test
	public void testPackagePrivateDispatch() throws Exception {
		final var sub = new OtherPackageSub();
		IuType.of(OtherPackageSub.class).method("callHook").exec(sub);
		new TransitiveSub().callHook();
		assertEquals(List.of("base hook", "transitive hook"), PackageBase.LOG);
		assertFalse(TypeUtils.isOverridden(PackageBase.class.getDeclaredMethod("hook"), OtherPackageSub.class));
	}

}
