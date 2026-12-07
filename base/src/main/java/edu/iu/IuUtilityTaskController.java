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

import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Controller for executing <strong>utility tasks</strong>.
 * 
 * <p>
 * A <strong>utility task</strong> is timed, potentially blocking, and
 * non-business critical. For example, establishing a database connection.
 * <strong>Utility tasks</strong> are not required to complete before the JVM
 * can exit.
 * </p>
 * 
 * <p>
 * To ensure threads are tied to the lowest level parent group possible, the
 * utility executor <em>should</em> be initialized by the main bootstrap method
 * or closest reasonable equivalent, i.e., ServletListener, as in the example
 * below.
 * </p>
 * 
 * <pre>
 * Class.forName(IuUtilityWorkloadController.class.getName());
 * </pre>
 * 
 * <p>
 * <strong>Implementation Note:</strong> The executor backing this workload
 * controller is deliberately small and cannot be configured. <strong>Utility
 * tasks</strong> <strong>should</strong> typically complete in 5ms or less
 * under normal environment conditions, and only run into exhaustion issues when
 * downstream resources slow down. The small size of the utility executor allow
 * {@link RejectedExecutionException} provide fail-fast behavior as preferable
 * to destabilizing the entire application.
 * </p>
 * 
 * @param <T> result type
 */
public class IuUtilityTaskController<T> implements UnsafeSupplier<T> {

	private static final Logger LOG = Logger.getLogger(IuUtilityTaskController.class.getName());

	/**
	 * Schedules interrupts for tasks that run past their expiration time.
	 */
	static final Timer TIMER;

	/**
	 * Runs <strong>utility tasks</strong>.
	 */
	static final ExecutorService EXEC;

	static {
		final var threadGroup = new ThreadGroup("iu-java-util");
		final var threadFactory = new ThreadFactory() {
			private int c;

			@Override
			public Thread newThread(Runnable r) {
				final var thread = new Thread(threadGroup, r, "iu-java-util/" + ++c);
				thread.setDaemon(true);
				return thread;
			}
		};
		TIMER = new Timer("iu-java-util", true);
		EXEC = new ThreadPoolExecutor(4, 16, 15L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(256, false),
				threadFactory);
	}

	private final Instant expires;
	private final Throwable callerStackTrace;
	private final TimerTask interrupt;
	private volatile Thread thread;
	private volatile Optional<T> result;
	private volatile Throwable error;

	/**
	 * Runs a <strong>utility task</strong>.
	 * 
	 * @param task    <strong>utility task</strong>
	 * @param expires {@link Instant} the task must be completed by
	 * @throws TimeoutException at {@code expires} if the task has not completed
	 *                          normally
	 * @throws Throwable        if thrown from the task
	 */
	public static void doBefore(UnsafeRunnable task, Instant expires) throws TimeoutException, Throwable {
		new IuUtilityTaskController<>(() -> {
			task.run();
			return null;
		}, expires).get();
	}

	/**
	 * Gets a value from a <strong>utility factory</strong>.
	 * 
	 * @param <T>     value type
	 * 
	 * @param factory <strong>utility factory</strong>
	 * @param expires {@link Instant} the value must be supplied by
	 * @return value
	 * @throws TimeoutException at {@code expires} if the value has not been
	 *                          supplied
	 * @throws Throwable        if thrown from the factory
	 */
	public static <T> T getBefore(UnsafeSupplier<T> factory, Instant expires) throws TimeoutException, Throwable {
		return new IuUtilityTaskController<>(factory, expires).get();
	}

	/**
	 * Creates a <strong>utility task</strong> controller.
	 *
	 * <p>
	 * If the task cannot be submitted because the utility executor is saturated,
	 * {@link #get()} throws the {@link RejectedExecutionException} without
	 * waiting. A task still queued when it expires never runs; {@link #get()}
	 * throws {@link TimeoutException}.
	 * </p>
	 *
	 * @param task    {@link UnsafeSupplier} <strong>utility task</strong>
	 * @param expires {@link Instant} the task will expire
	 */
	public IuUtilityTaskController(UnsafeSupplier<T> task, Instant expires) {
		this(task, expires, EXEC, TIMER);
	}

	/**
	 * Creates a <strong>utility task</strong> controller with an explicit executor
	 * and timer.
	 *
	 * <p>
	 * Test seam: the public constructor always delegates with {@link #EXEC} and
	 * {@link #TIMER}. Tests substitute either to control when the task starts and
	 * when the expiration interrupt fires.
	 * </p>
	 *
	 * @param task     {@link UnsafeSupplier} <strong>utility task</strong>
	 * @param expires  {@link Instant} the task will expire
	 * @param executor {@link Executor} to run the task on
	 * @param timer    {@link Timer} to schedule the expiration interrupt on
	 */
	IuUtilityTaskController(UnsafeSupplier<T> task, Instant expires, Executor executor, Timer timer) {
		this.expires = expires;

		final var context = Thread.currentThread().getContextClassLoader();
		interrupt = guard(this::expire);
		callerStackTrace = new Throwable("caller stack trace");

		timer.schedule(interrupt, Date.from(expires.plusMillis(250L)));
		try {
			executor.execute(() -> {
				final Thread thread;
				synchronized (IuUtilityTaskController.this) {
					if (error == null //
							&& !Instant.now().isBefore(expires))
						error = expiredBeforeStart();
					if (error != null) {
						IuUtilityTaskController.this.notifyAll();
						return;
					}
					thread = this.thread = Thread.currentThread();
				}

				final var restoreContext = thread.getContextClassLoader();
				try {
					thread.setContextClassLoader(context);
					result = Optional.ofNullable(task.get());
				} catch (Throwable e) {
					e.addSuppressed(callerStackTrace);
					error = e;
				} finally {
					thread.setContextClassLoader(restoreContext);
					interrupt.cancel();

					synchronized (IuUtilityTaskController.this) {
						this.thread = null;
						IuUtilityTaskController.this.notifyAll();
					}
				}
			});
		} catch (RejectedExecutionException e) {
			interrupt.cancel();
			e.addSuppressed(callerStackTrace);
			synchronized (this) {
				error = e;
				notifyAll();
			}
		}
	}

	/**
	 * Wraps a timer task body so no exception can escape to, and terminate, the
	 * shared timer thread.
	 *
	 * @param body timer task body
	 * @return {@link TimerTask} that runs the body and logs anything it throws
	 */
	static TimerTask guard(Runnable body) {
		return new TimerTask() {
			@Override
			public void run() {
				try {
					body.run();
				} catch (Throwable e) {
					LOG.log(Level.WARNING, e, () -> "Unexpected error in utility task timer");
				}
			}
		};
	}

	/**
	 * Handles expiration: interrupts the task if it is running, or marks it
	 * expired so it never runs if it has not started.
	 */
	private synchronized void expire() {
		if (result != null || error != null)
			return;

		final var thread = this.thread;
		if (thread == null) {
			error = expiredBeforeStart();
			notifyAll();
		} else
			thread.interrupt();
	}

	/**
	 * Creates the error reported for a task that expired before it started.
	 *
	 * @return {@link TimeoutException}
	 */
	private TimeoutException expiredBeforeStart() {
		final var e = new TimeoutException("Utility task expired at " + expires + " before it started");
		e.addSuppressed(callerStackTrace);
		return e;
	}

	@Override
	public T get() throws Throwable {
		IuObject.waitFor(this, () -> result != null || error != null, expires);
		if (error != null)
			throw error;
		else
			return result.orElse(null);
	}

}
