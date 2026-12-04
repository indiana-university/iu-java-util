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
package edu.iu.type.testresources;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import edu.iu.type.DefaultInterceptor;
import edu.iu.type.IuType;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import jakarta.interceptor.AroundConstruct;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.ExcludeClassInterceptors;
import jakarta.interceptor.ExcludeDefaultInterceptors;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.Interceptors;
import jakarta.interceptor.InvocationContext;

/**
 * Interceptor and target fixtures.
 */
@SuppressWarnings({ "javadoc", "unused" })
public class InterceptorSupport {

	public static final List<String> LOG = new ArrayList<>();
	public static int created;

	public static class Recording {
		public Recording() {
			created++;
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("recording " + ctx.getMethod().getName());
			return ctx.proceed();
		}

		@PreDestroy
		public void destroy() {
			LOG.add("recording destroyed");
		}
	}

	public static class Super {
		@AroundInvoke
		public Object superAround(InvocationContext ctx) throws Exception {
			LOG.add("super");
			return ctx.proceed();
		}
	}

	public static class Sub extends Super {
		@AroundInvoke
		public Object subAround(InvocationContext ctx) throws Exception {
			LOG.add("sub");
			return ctx.proceed();
		}
	}

	public static class Overriding extends Super {
		@Override
		public Object superAround(InvocationContext ctx) throws Exception {
			LOG.add("overriding");
			return ctx.proceed();
		}

		@AroundInvoke
		public Object own(InvocationContext ctx) throws Exception {
			LOG.add("own");
			return ctx.proceed();
		}

		// same name, different signature: an overload, not an override
		public Object superAround() {
			return null;
		}
	}

	public static class BadConstructReturn {
		@AroundConstruct
		public String around(InvocationContext ctx) throws Exception {
			return null;
		}
	}

	@Interceptors(BadConstructReturn.class)
	public static class UsesBadConstructReturn {
		public UsesBadConstructReturn() {
		}
	}

	public interface WithDefault {
		default String value() {
			return "default";
		}
	}

	public static class ImplementsDefault implements WithDefault {
	}

	public static class PrivateSuper {
		@AroundInvoke
		private Object hidden(InvocationContext ctx) throws Exception {
			LOG.add("hidden");
			return ctx.proceed();
		}
	}

	public static class PrivateSub extends PrivateSuper {
		private Object hidden(InvocationContext ctx) throws Exception {
			throw new AssertionError("not an override of a private method");
		}
	}

	public static class Data {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			ctx.getContextData().put("data", "from data");
			return ctx.proceed();
		}
	}

	public static class ReadsData {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("read " + ctx.getContextData().get("data"));
			return ctx.proceed();
		}
	}

	public static class Doubling {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			final var params = ctx.getParameters();
			ctx.setParameters(new Object[] { (Integer) params[0] * 2, (Integer) params[1] * 2 });
			return ctx.proceed();
		}
	}

	public static class BadParameters {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			if (ctx.getParameters().length == 1) {
				ctx.setParameters(new Object[] { null });
				return ctx.proceed();
			}

			try {
				ctx.setParameters(null);
			} catch (IllegalArgumentException e) {
				LOG.add("null");
			}
			try {
				ctx.setParameters(new Object[0]);
			} catch (IllegalArgumentException e) {
				LOG.add("length");
			}
			try {
				ctx.setParameters(new Object[] { "a", "b" });
			} catch (IllegalArgumentException e) {
				LOG.add("type");
			}
			try {
				ctx.setParameters(new Object[] { null, 1 });
			} catch (IllegalArgumentException e) {
				LOG.add("primitive");
			}
			LOG.add("timer " + ctx.getTimer() + " constructor " + ctx.getConstructor() + " target " + (ctx.getTarget() != null));
			return ctx.proceed();
		}
	}

	public static class Blocking {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return "blocked";
		}
	}

	public static class Twice {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed().toString() + ctx.proceed();
		}
	}

	public static class Failing {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			throw new IllegalStateException("failed in interceptor");
		}
	}

	public static class FailsOnDestroy {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}

		@PreDestroy
		public void destroy() {
			throw new IllegalStateException("failed on destroy");
		}
	}

	public static class Constructing {
		@AroundConstruct
		public void around(InvocationContext ctx) throws Exception {
			LOG.add("construct " + ctx.getConstructor().getParameterCount() + " " + (ctx.getMethod() == null));
			ctx.setParameters(new Object[] { ctx.getParameters()[0] + " intercepted" });
			ctx.proceed();
			LOG.add("constructed " + ((Constructed) ctx.getTarget()).value);
		}

		@AroundInvoke
		public Object invoked(InvocationContext ctx) throws Exception {
			LOG.add("invoked");
			return ctx.proceed();
		}
	}

	public static class ConstructingObject {
		@AroundConstruct
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}
	}

	public static class ConstructBlocking {
		@AroundConstruct
		public void around(InvocationContext ctx) throws Exception {
		}
	}

	public static class StaticInterceptor {
		@AroundInvoke
		public static Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}
	}

	public static class VoidInterceptor {
		@AroundInvoke
		public void around(InvocationContext ctx) throws Exception {
		}
	}

	public static class WrongParameterInterceptor {
		@AroundInvoke
		public Object around(Object ctx) throws Exception {
			return null;
		}
	}

	public static class NoParameterInterceptor {
		@AroundInvoke
		public Object around() throws Exception {
			return null;
		}
	}

	public static class TwoInterceptor {
		@AroundInvoke
		public Object one(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}

		@AroundInvoke
		public Object two(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}
	}

	@Interceptor
	@Interceptors(Recording.class)
	public static class AnInterceptorTarget {
		public String value() {
			return "value";
		}
	}

	@DefaultInterceptor
	public static class DefaultRecording {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("default " + ctx.getMethod().getName());
			return ctx.proceed();
		}
	}

	@DefaultInterceptor(scope = DefaultInterceptor.Scope.CLASS_LOADER)
	public static class ClassLoaderDefaultRecording {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("class loader default " + ctx.getMethod().getName());
			return ctx.proceed();
		}
	}

	@DefaultInterceptor(scope = DefaultInterceptor.Scope.CONTAINER)
	public static class ContainerDefaultRecording {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("container default " + ctx.getMethod().getName());
			return ctx.proceed();
		}
	}

	public static class Plain {
		public String value() {
			return "plain";
		}
	}

	@ExcludeDefaultInterceptors
	public static class ExcludesDefaults {
		public String value() {
			return "excluded";
		}
	}

	public static class ExcludesDefaultsOnMethod {
		@ExcludeDefaultInterceptors
		public String value() {
			return "excluded";
		}
	}

	@Interceptors(Recording.class)
	public static class OnClass {
		public String echo(String value) {
			return value;
		}

		public int add(int a, int b) {
			return a + b;
		}

		public static String staticEcho(String value) {
			return value;
		}

		@ExcludeClassInterceptors
		public String excluded() {
			return "excluded";
		}

		@PostConstruct
		public void init() {
			LOG.add("init");
		}

		@PreDestroy
		public void close() {
			LOG.add("close");
		}
	}

	public static class OnMethod {
		@Interceptors(Recording.class)
		public String echo(String value) {
			return value;
		}

		public String plain() {
			return "plain";
		}
	}

	public static class OnSelf {
		public static String staticValue() {
			return "static";
		}

		@AroundInvoke
		private Object self(InvocationContext ctx) throws Exception {
			LOG.add("self");
			return ctx.proceed();
		}

		public String value() {
			return "self";
		}
	}

	@Interceptors({ Sub.class, Recording.class })
	public static class Ordered {
		@Interceptors(ReadsData.class)
		public String value() {
			LOG.add("value");
			return "ordered";
		}

		@AroundInvoke
		private Object self(InvocationContext ctx) throws Exception {
			LOG.add("self");
			return ctx.proceed();
		}
	}

	@Interceptors({ Data.class, ReadsData.class })
	public static class SharesData {
		public String value() {
			return "data";
		}
	}

	@Interceptors(Doubling.class)
	public static class DoublesParameters {
		public int add(int a, int b) {
			return a + b;
		}
	}

	@Interceptors(BadParameters.class)
	public static class ChecksParameters {
		public int add(int a, int b) {
			return a + b;
		}

		public String name(String name) {
			return name;
		}
	}

	@Interceptors(Blocking.class)
	public static class Blocked {
		public String value() {
			throw new AssertionError("blocked");
		}
	}

	@Interceptors(Twice.class)
	public static class CalledTwice {
		public String value() {
			LOG.add("value");
			return "x";
		}
	}

	@Interceptors(Failing.class)
	public static class FailsInInterceptor {
		public String value() {
			throw new AssertionError("failed");
		}
	}

	@Interceptors(FailsOnDestroy.class)
	public static class DestroyFails {
		public String value() {
			return "value";
		}
	}

	@Interceptors(FailsOnDestroy.class)
	public static class DestroyFailsBoth {
		public String value() {
			return "value";
		}

		@PreDestroy
		public void destroy() {
			throw new IllegalStateException("target failed on destroy");
		}
	}

	@Interceptors(Overriding.class)
	public static class UsesOverriding {
		public String value() {
			return "value";
		}
	}

	@Interceptors(PrivateSub.class)
	public static class UsesPrivateSub {
		public String value() {
			return "value";
		}
	}

	@Interceptors(Constructing.class)
	public static class Constructed {
		public final String value;

		public Constructed(String value) {
			this.value = value;
		}

		public String value() {
			return value;
		}
	}

	@Interceptors(ConstructingObject.class)
	public static class ConstructedByObject {
		public ConstructedByObject() {
		}
	}

	@Interceptors(ConstructBlocking.class)
	public static class ConstructBlocked {
		public ConstructBlocked() {
		}
	}

	@Interceptors(StaticInterceptor.class)
	public static class UsesStatic {
		public String value() {
			return "value";
		}
	}

	@Interceptors(VoidInterceptor.class)
	public static class UsesVoid {
		public String value() {
			return "value";
		}
	}

	@Interceptors(WrongParameterInterceptor.class)
	public static class UsesWrongParameter {
		public String value() {
			return "value";
		}
	}

	@Interceptors(NoParameterInterceptor.class)
	public static class UsesNoParameter {
		public String value() {
			return "value";
		}
	}

	@Interceptors(TwoInterceptor.class)
	public static class UsesTwo {
		public String value() {
			return "value";
		}
	}

	public static class InitializedSuper {
		@PostConstruct
		private void superInit() {
			LOG.add("interceptor super init");
		}
	}

	public static class Initialized extends InitializedSuper {
		@PostConstruct
		void init() {
			LOG.add("interceptor init");
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("initialized " + ctx.getMethod().getName());
			return ctx.proceed();
		}

		@PreDestroy
		void destroy() {
			LOG.add("interceptor destroyed");
		}
	}

	@Interceptors(Initialized.class)
	public static class UsesInitialized {
		public String value() {
			return "value";
		}
	}

	// holds the first @PostConstruct until released, so a second first call on
	// the same target overlaps creation of the interceptor instance
	public static class Gated {
		public static volatile CountDownLatch entered = new CountDownLatch(1);
		public static volatile CountDownLatch release = new CountDownLatch(1);
		public static final AtomicInteger initialized = new AtomicInteger();
		public static final AtomicInteger destroyed = new AtomicInteger();
		public static final List<Object> intercepted = Collections.synchronizedList(new ArrayList<>());
		public static volatile boolean fail;

		public static void reset() {
			entered = new CountDownLatch(1);
			release = new CountDownLatch(1);
			initialized.set(0);
			destroyed.set(0);
			intercepted.clear();
			fail = false;
		}

		@PostConstruct
		void init() throws InterruptedException {
			if (initialized.incrementAndGet() == 1) {
				entered.countDown();
				release.await(10, TimeUnit.SECONDS);
				if (fail)
					throw new IllegalStateException("gated failure");
			}
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			intercepted.add(this);
			return ctx.proceed();
		}

		@PreDestroy
		void destroy() {
			destroyed.incrementAndGet();
		}
	}

	@Interceptors(Gated.class)
	public static class UsesGated {
		public String value() {
			return "value";
		}
	}

	public static class FailsOnInit {
		@PostConstruct
		void init() {
			throw new IllegalStateException("failed on init");
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}
	}

	// @PostConstruct calls a method on the target it intercepts, so its own
	// creation is circular
	public static class Reentrant {
		public static volatile UsesReentrant target;
		public static final AtomicInteger initialized = new AtomicInteger();

		@PostConstruct
		void init() throws Exception {
			initialized.incrementAndGet();
			IuType.of(UsesReentrant.class).method("value").exec(target);
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}
	}

	@Interceptors(Reentrant.class)
	public static class UsesReentrant {
		public String value() {
			return "value";
		}
	}

	// @PostConstruct calls a method on the same target intercepted by another
	// interceptor class, which is not circular
	public static class NestedOuter {
		public static volatile UsesNested target;

		@PostConstruct
		void init() throws Exception {
			LOG.add("outer init " + IuType.of(UsesNested.class).method("inner").exec(target));
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("outer " + ctx.getMethod().getName());
			return ctx.proceed();
		}

		@PreDestroy
		void destroy() {
			LOG.add("outer destroyed");
		}
	}

	public static class NestedInner {
		@PostConstruct
		void init() {
			LOG.add("inner init");
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			LOG.add("inner " + ctx.getMethod().getName());
			return ctx.proceed();
		}

		@PreDestroy
		void destroy() {
			LOG.add("inner destroyed");
		}
	}

	public static class UsesNested {
		@Interceptors(NestedOuter.class)
		public String outer() {
			return "outer";
		}

		@Interceptors(NestedInner.class)
		public String inner() {
			return "inner";
		}
	}

	// while one thread initializes CrossA for a UsesCrossA, and another CrossB for
	// a UsesCrossB, each calls the other's target, so each waits for the other
	public static class Cross {
		public static volatile boolean cross;
		public static volatile CountDownLatch aEntered = new CountDownLatch(1);
		public static volatile CountDownLatch bEntered = new CountDownLatch(1);
		public static volatile UsesCrossA a;
		public static volatile UsesCrossB b;

		public static void reset() {
			cross = true;
			aEntered = new CountDownLatch(1);
			bEntered = new CountDownLatch(1);
			a = new UsesCrossA();
			b = new UsesCrossB();
		}

		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}
	}

	public static class CrossA extends Cross {
		@PostConstruct
		void init() throws Exception {
			if (cross) {
				aEntered.countDown();
				if (!bEntered.await(10, TimeUnit.SECONDS))
					throw new IllegalStateException("timed out");
				IuType.of(UsesCrossB.class).method("value").exec(b);
			}
		}
	}

	public static class CrossB extends Cross {
		@PostConstruct
		void init() throws Exception {
			if (cross) {
				bEntered.countDown();
				if (!aEntered.await(10, TimeUnit.SECONDS))
					throw new IllegalStateException("timed out");
				IuType.of(UsesCrossA.class).method("value").exec(a);
			}
		}
	}

	@Interceptors(CrossA.class)
	public static class UsesCrossA {
		public String value() {
			return "a";
		}
	}

	@Interceptors(CrossB.class)
	public static class UsesCrossB {
		public String value() {
			return "b";
		}
	}

	@Interceptors(FailsOnInit.class)
	public static class UsesFailsOnInit {
		public String value() {
			return "value";
		}
	}

	// lifecycle callback interceptor methods are not supported
	public static class InterceptsPostConstruct {
		@AroundInvoke
		public Object around(InvocationContext ctx) throws Exception {
			return ctx.proceed();
		}

		@PostConstruct
		void postConstruct(InvocationContext ctx) throws Exception {
			ctx.proceed();
		}
	}

	@Interceptors(InterceptsPostConstruct.class)
	public static class UsesInterceptsPostConstruct {
		public String value() {
			return "value";
		}
	}

	public static class InterceptsPreDestroySuper {
		@PreDestroy
		void preDestroy(InvocationContext ctx) throws Exception {
			ctx.proceed();
		}
	}

	public static class InterceptsPreDestroy extends InterceptsPreDestroySuper {
	}

	public static class UsesInterceptsPreDestroy {
		@Interceptors(InterceptsPreDestroy.class)
		public UsesInterceptsPreDestroy() {
		}
	}

	@Interceptors(Recording.class)
	public static class InterceptedResource {
		private Object resource;

		public Object getResource() {
			return resource;
		}

		@Resource
		public void setResource(Object resource) {
			this.resource = resource;
		}

		private String hidden() {
			return "hidden";
		}
	}

}
