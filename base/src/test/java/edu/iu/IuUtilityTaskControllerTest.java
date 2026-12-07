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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;

@SuppressWarnings("javadoc")
public class IuUtilityTaskControllerTest {

	@Test
	public void testTask() throws Throwable {
		assertEquals("foo", new IuUtilityTaskController<>(() -> "foo", Instant.now().plusSeconds(1L)).get());
	}

	@Test
	public void testGetBefore() throws Throwable {
		assertEquals("foo", IuUtilityTaskController.getBefore(() -> "foo", Instant.now().plusSeconds(100L)));
	}

	@Test
	public void testDoBefore() throws Throwable {
		class Box {
			boolean done;
		}
		final var box = new Box();
		IuUtilityTaskController.doBefore(() -> {
			box.done = true;
		}, Instant.now().plusSeconds(1L));
		assertTrue(box.done);
	}

	@Test
	public void testError() throws Throwable {
		final var e = new Exception();
		assertSame(e, assertThrows(Exception.class, () -> IuUtilityTaskController.getBefore(() -> {
			throw e;
		}, Instant.now().plusSeconds(1L))));
	}

	@Test
	public void testTimeout() throws Throwable {
		final var t = System.currentTimeMillis();
		assertThrows(TimeoutException.class, () -> IuUtilityTaskController.doBefore(() -> {
			Thread.sleep(2000L);
		}, Instant.now().plusSeconds(1L)));
		assertTrue(System.currentTimeMillis() - t < 1500L, Long.toString(t - System.currentTimeMillis()));
	}

	/**
	 * Timer that captures scheduled tasks instead of running them.
	 */
	private static class CaptureTimer extends Timer {
		TimerTask task;

		CaptureTimer() {
			super(true);
			cancel();
		}

		@Override
		public void schedule(TimerTask task, Date time) {
			this.task = task;
		}
	}

	/**
	 * Executor that captures submitted tasks instead of running them, simulating a
	 * saturated utility executor with the task still queued.
	 */
	private static class CaptureExecutor implements Executor {
		Runnable command;

		@Override
		public void execute(Runnable command) {
			this.command = command;
		}
	}

	private static boolean expiredBeforeStart(IuUtilityTaskController<?> controller) {
		try {
			controller.get();
			return false;
		} catch (TimeoutException e) {
			return e.getMessage().endsWith(" before it started");
		} catch (Throwable e) {
			return false;
		}
	}

	@Test
	public void testExpiresWhileQueuedRealTimer() throws Throwable {
		final var ran = new AtomicBoolean();
		final var exec = new CaptureExecutor();
		final var controller = new IuUtilityTaskController<>(() -> {
			ran.set(true);
			return "foo";
		}, Instant.now().plusMillis(50L), exec, IuUtilityTaskController.TIMER);

		// waiter times out at expires, before the interrupt fires
		assertThrows(TimeoutException.class, controller::get);

		// the shared timer fires 250ms later and must mark the task expired
		final var deadline = Instant.now().plusSeconds(5L);
		while (!expiredBeforeStart(controller) && Instant.now().isBefore(deadline))
			Thread.sleep(10L);
		assertTrue(expiredBeforeStart(controller));

		// the queued task starts late, but does not run the work
		exec.command.run();
		assertFalse(ran.get());
		assertTrue(expiredBeforeStart(controller));

		// the shared timer survived
		assertEquals("bar", IuUtilityTaskController.getBefore(() -> "bar", Instant.now().plusSeconds(5L)));
	}

	@Test
	public void testExpiresBeforeStart() throws Throwable {
		final var ran = new AtomicBoolean();
		final var exec = new CaptureExecutor();
		final var timer = new CaptureTimer();
		final var controller = new IuUtilityTaskController<>(() -> {
			ran.set(true);
			return "foo";
		}, Instant.now().plusSeconds(60L), exec, timer);

		timer.task.run();
		final var e = assertThrows(TimeoutException.class, controller::get);
		assertTrue(e.getMessage().endsWith(" before it started"), e::getMessage);
		assertEquals("caller stack trace", e.getSuppressed()[0].getMessage());

		exec.command.run();
		assertFalse(ran.get());
		assertSame(e, assertThrows(TimeoutException.class, controller::get));

		// firing again after expiration is a no-op
		timer.task.run();
		assertSame(e, assertThrows(TimeoutException.class, controller::get));
	}

	@Test
	public void testStartsAfterExpires() throws Throwable {
		final var ran = new AtomicBoolean();
		final var exec = new CaptureExecutor();
		final var timer = new CaptureTimer();
		final var controller = new IuUtilityTaskController<>(() -> {
			ran.set(true);
			return "foo";
		}, Instant.now().minusSeconds(1L), exec, timer);

		exec.command.run();
		assertFalse(ran.get());
		assertTrue(expiredBeforeStart(controller));

		timer.task.run();
		assertTrue(expiredBeforeStart(controller));
	}

	@Test
	public void testInterruptAfterCompletion() throws Throwable {
		final var timer = new CaptureTimer();
		final var controller = new IuUtilityTaskController<>(() -> "foo", Instant.now().plusSeconds(60L), Runnable::run,
				timer);
		timer.task.run();
		assertFalse(Thread.interrupted());
		assertEquals("foo", controller.get());
	}

	@Test
	public void testInterruptRunning() throws Throwable {
		final var timer = new CaptureTimer();
		final var started = new CountDownLatch(1);
		final var controller = new IuUtilityTaskController<>(() -> {
			started.countDown();
			Thread.sleep(60000L);
			return "foo";
		}, Instant.now().plusSeconds(60L), IuUtilityTaskController.EXEC, timer);

		assertTrue(started.await(5L, TimeUnit.SECONDS));
		timer.task.run();
		final var e = assertThrows(InterruptedException.class, controller::get);
		assertEquals("caller stack trace", e.getSuppressed()[0].getMessage());
	}

	@Test
	public void testRejected() throws Throwable {
		final var rejected = new RejectedExecutionException();
		final var controller = new IuUtilityTaskController<>(() -> "foo", Instant.now().plusSeconds(60L), command -> {
			throw rejected;
		}, IuUtilityTaskController.TIMER);

		final var t = System.currentTimeMillis();
		assertSame(rejected, assertThrows(RejectedExecutionException.class, controller::get));
		assertTrue(System.currentTimeMillis() - t < 1000L);
		assertEquals("caller stack trace", rejected.getSuppressed()[0].getMessage());

		// the shared timer survived
		assertEquals("bar", IuUtilityTaskController.getBefore(() -> "bar", Instant.now().plusSeconds(5L)));
	}

	@Test
	public void testGuardLogsUnexpectedError() {
		final var log = Logger.getLogger(IuUtilityTaskController.class.getName());
		final var records = new ArrayList<LogRecord>();
		final var handler = new Handler() {
			@Override
			public void publish(LogRecord record) {
				records.add(record);
			}

			@Override
			public void flush() {
			}

			@Override
			public void close() {
			}
		};
		final var useParent = log.getUseParentHandlers();
		log.setUseParentHandlers(false);
		log.addHandler(handler);
		try {
			final var error = new IllegalStateException();
			IuUtilityTaskController.guard(() -> {
				throw error;
			}).run();
			assertEquals(1, records.size());
			assertEquals(Level.WARNING, records.get(0).getLevel());
			assertSame(error, records.get(0).getThrown());
		} finally {
			log.removeHandler(handler);
			log.setUseParentHandlers(useParent);
		}
	}

}
