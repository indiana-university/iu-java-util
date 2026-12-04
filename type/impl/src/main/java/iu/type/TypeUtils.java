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

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;

import edu.iu.UnsafeRunnable;
import edu.iu.UnsafeSupplier;
import edu.iu.type.IuType;

/**
 * Miscellaneous type introspection utilities.
 */
final class TypeUtils {

	/**
	 * Gets the context class loader appropriate for a given annotated element.
	 * 
	 * @param element annotated element
	 * @return class loader that loaded the element
	 */
	static ClassLoader getContext(AnnotatedElement element) {
		if (element instanceof Class)
			return ((Class<?>) element).getClassLoader();
		else if (element instanceof Executable)
			return ((Executable) element).getDeclaringClass().getClassLoader();
		else if (element instanceof Field)
			return ((Field) element).getDeclaringClass().getClassLoader();
		else if (element instanceof Parameter)
			return ((Parameter) element).getDeclaringExecutable().getDeclaringClass().getClassLoader();
		else
			throw new UnsupportedOperationException("Cannot determine context for " + element);
	}

	/**
	 * Invokes an {@link UnsafeSupplier} using a specific context class loader.
	 * 
	 * @param <T>           return type
	 * @param contextLoader {@link ClassLoader}
	 * @param supplier      {@link UnsafeSupplier}
	 * @return result of {@link UnsafeSupplier#get()}
	 * 
	 * @throws Throwable from {@link UnsafeSupplier#get()}
	 */
	static <T> T callWithContext(ClassLoader contextLoader, UnsafeSupplier<T> supplier) throws Throwable {
		if (contextLoader == null)
			contextLoader = ClassLoader.getPlatformClassLoader();

		var current = Thread.currentThread();
		var loader = current.getContextClassLoader();
		try {
			current.setContextClassLoader(contextLoader);
			return supplier.get();
		} finally {
			current.setContextClassLoader(loader);
		}
	}

	/**
	 * Invokes an {@link UnsafeRunnable} using a specific context class loader.
	 * 
	 * @param contextLoader {@link ClassLoader}
	 * @param runnable      {@link UnsafeRunnable}
	 * 
	 * @throws Throwable from {@link UnsafeRunnable#run()}
	 */
	static void callWithContext(ClassLoader contextLoader, UnsafeRunnable runnable) throws Throwable {
		var current = Thread.currentThread();
		var loader = current.getContextClassLoader();
		try {
			current.setContextClassLoader(contextLoader);
			runnable.run();
		} finally {
			current.setContextClassLoader(loader);
		}
	}

	/**
	 * Invokes an {@link UnsafeSupplier} using a context appropriate for an
	 * annotated element.
	 * 
	 * @param <T>      return type
	 * @param element  {@link AnnotatedElement}
	 * @param supplier {@link UnsafeSupplier}
	 * @return result of {@link UnsafeSupplier#get()}
	 * 
	 * @throws Throwable from {@link UnsafeSupplier#get()}
	 */
	static <T> T callWithContext(AnnotatedElement element, UnsafeSupplier<T> supplier) throws Throwable {
		return callWithContext(getContext(element), supplier);
	}

	/**
	 * Prints a generic type.
	 * 
	 * @param type generic type
	 * @return human-readable form
	 */
	static String printType(Type type) {
		if (type instanceof Class) {
			var c = (Class<?>) type;
			if (c.isArray())
				return printType(c.componentType()) + "[]";
			else
				return c.getSimpleName();
		} else if (type instanceof GenericArrayType) {
			var genericArrayType = (GenericArrayType) type;
			var genericComponentType = genericArrayType.getGenericComponentType();
			return printType(genericComponentType) + "[]";
		} else if (type instanceof ParameterizedType) {
			var parameterizedType = (ParameterizedType) type;
			StringBuilder sb = new StringBuilder(printType(parameterizedType.getRawType()));
			sb.append('<');
			var l = sb.length();
			for (var actualTypeArgument : parameterizedType.getActualTypeArguments()) {
				if (sb.length() > l)
					sb.append(',');
				sb.append(printType(actualTypeArgument));
			}
			sb.append('>');
			return sb.toString();
		} else
			return type.toString();
	}

	/**
	 * Refers to a type in a hierarchy, for internal use by {@link TypeTemplate} and
	 * {@link TypeFacade}.
	 * 
	 * @param <T>          referrer type
	 * @param referrerType referrer type facade
	 * @param hierarchy    referrer's type hierarchy
	 * @param referentType generic referent type to match
	 * 
	 * @return inherited type facade with same erasure as the {@code referentType}
	 */
	static <T> IuType<?, ? super T> referTo(IuType<?, T> referrerType, Iterable<TypeFacade<?, ? super T>> hierarchy,
			Type referentType) {
		var erasedClass = TypeFactory.getErasedClass(referentType);
		if (erasedClass == referrerType.erasedClass())
			return referrerType;

		for (var superType : hierarchy)
			if (superType.erasedClass() == erasedClass)
				return superType;

		throw new IllegalArgumentException(
				printType(referentType) + " not present in type hierarchy for " + referrerType + "; " + hierarchy);
	}

	/**
	 * Determines if a method is overridden for instances of a class, as defined by
	 * JLS §8.4.8.1.
	 *
	 * <p>
	 * The method is overridden when a class from {@code subclass} up to, but not
	 * including, the method's declaring class declares an instance method with the
	 * same name and parameter types that overrides it:
	 * </p>
	 * <ul>
	 * <li>A public or protected method is overridden by any such method.</li>
	 * <li>A package-private method is overridden only by a method declared in the
	 * same runtime package, i.e., with the same package name and class loader. A
	 * class in another package overrides it only transitively, by overriding a
	 * public or protected method that overrides it in the same package.</li>
	 * <li>A private or static method is never overridden.</li>
	 * </ul>
	 * <p>
	 * A private or static method never overrides. Neither does a visibility bridge
	 * (see {@link #isOverrideBridge(Method, Method[])}), which forwards to the
	 * method it appears to override.
	 * </p>
	 * <p>
	 * Only {@code subclass} and its superclasses are examined, so a method
	 * declared by an interface is overridden only by a method declared by a
	 * class.
	 * </p>
	 *
	 * @param method   method
	 * @param subclass class to check, typically the runtime class of an instance
	 * @return true if {@code subclass}, or a superclass of {@code subclass} that is
	 *         a subclass of the method's declaring class, declares a method that
	 *         overrides {@code method}; false if not, including when
	 *         {@code subclass} is the declaring class or isn't a subclass of it
	 */
	static boolean isOverridden(Method method, Class<?> subclass) {
		final var modifiers = method.getModifiers();
		if (Modifier.isPrivate(modifiers) || Modifier.isStatic(modifiers))
			return false;

		final var declaringClass = method.getDeclaringClass();
		if (!declaringClass.isAssignableFrom(subclass))
			return false;

		for (Class<?> c = subclass; c != null && c != declaringClass; c = c.getSuperclass()) {
			final var declaredMethods = c.getDeclaredMethods();
			for (final var candidate : declaredMethods)
				if (overrides(candidate, method, declaredMethods))
					return true;
		}
		return false;
	}

	/**
	 * Determines if a method declared by a subclass directly overrides a
	 * non-private, non-static method declared by a superclass.
	 *
	 * @param candidate       method declared by the subclass
	 * @param method          method declared by the superclass
	 * @param declaredMethods all methods declared by the subclass
	 * @return true if {@code candidate} overrides {@code method}
	 */
	private static boolean overrides(Method candidate, Method method, Method[] declaredMethods) {
		if (!candidate.getName().equals(method.getName()) //
				|| !Arrays.equals(candidate.getParameterTypes(), method.getParameterTypes()))
			return false;

		final var candidateModifiers = candidate.getModifiers();
		if (Modifier.isPrivate(candidateModifiers) //
				|| Modifier.isStatic(candidateModifiers) //
				|| (candidate.isBridge() && !isOverrideBridge(candidate, declaredMethods)))
			return false;

		final var modifiers = method.getModifiers();
		if (Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers))
			return true;

		final var declaringClass = method.getDeclaringClass();
		final var candidateClass = candidate.getDeclaringClass();
		return declaringClass.getPackageName().equals(candidateClass.getPackageName()) //
				&& declaringClass.getClassLoader() == candidateClass.getClassLoader();
	}

	/**
	 * Determines if a bridge method forwards to an override declared by the same
	 * class.
	 *
	 * <p>
	 * javac emits two kinds of bridge:
	 * </p>
	 * <ul>
	 * <li>A generic or covariant bridge, e.g. {@code get(Object)} forwarding to
	 * the class's own {@code get(String)}, which overrides the inherited method
	 * the bridge's signature matches.</li>
	 * <li>A visibility bridge, which a public class declares for each public
	 * method it inherits from a non-public superclass. It forwards to the
	 * inherited method, which is not overridden.</li>
	 * </ul>
	 * <p>
	 * A bridge is taken as an override bridge when the class also declares a
	 * non-synthetic method with the same name and number of parameters. A
	 * visibility bridge for a method that the class only overloads with the same
	 * number of parameters is therefore treated as an override bridge, and hides
	 * the inherited method.
	 * </p>
	 *
	 * @param bridge          bridge method
	 * @param declaredMethods all methods declared by the bridge's class
	 * @return true if the bridge forwards to an override; false if it is a
	 *         visibility bridge
	 */
	static boolean isOverrideBridge(Method bridge, Method[] declaredMethods) {
		for (final var method : declaredMethods)
			if (!method.isSynthetic() //
					&& method.getName().equals(bridge.getName()) //
					&& method.getParameterCount() == bridge.getParameterCount())
				return true;
		return false;
	}

	private TypeUtils() {
	}

}
