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
package edu.iu.jdbc.pool;

import java.sql.SQLException;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;

import javax.sql.PooledConnection;

/**
 * Holds a {@link PooledConnection}.
 *
 * <p>
 * A holder is <em>lent</em> from {@link #usageStarted(ScheduledFuture)} until
 * the first subsequent {@link #usageComplete()}, and only a lent holder may be
 * returned to the pool. The pool runs {@link #validate(String)} before
 * {@link #usageStarted(ScheduledFuture)}, so the
 * {@link javax.sql.ConnectionEventListener#connectionClosed(javax.sql.ConnectionEvent)
 * connectionClosed} event the driver fires when validation closes its logical
 * connection finds the holder not lent and is ignored, rather than placing the
 * connection back in the reusable queue while it is being checked out. Any
 * duplicate return of a connection that is no longer lent is likewise ignored.
 * </p>
 */
class PooledConnectionHolder {

	/** {@link PooledConnection} instance. */
	final PooledConnection pooledConnection;

	/** {@link Instant} the connection was initiated. */
	final Instant initiated;

	private volatile Instant lastUse;
	private volatile int usageCount;
	private ScheduledFuture<?> reaperTask;
	private boolean lent;

	/**
	 * Constructor
	 * 
	 * @param pooledConnection {@link PooledConnection} instance
	 * @param initiated        {@link Instant} the connection was initiated.
	 */
	PooledConnectionHolder(PooledConnection pooledConnection, Instant initiated) {
		this.initiated = initiated;
		this.pooledConnection = pooledConnection;
	}

	/**
	 * Invoked immediately before a validated connection is lent from the pool;
	 * marks the holder as lent.
	 *
	 * @param reaperTask abandoned connection reaper task to be canceled by
	 *                   {@link #usageComplete()}
	 */
	synchronized void usageStarted(ScheduledFuture<?> reaperTask) {
		this.reaperTask = reaperTask;
		lent = true;
	}

	/**
	 * Ends a usage started by {@link #usageStarted(ScheduledFuture)}: cancels the
	 * abandoned connection reaper task, increments the number of times the
	 * connection has been used, sets the last usage time to the current time, and
	 * clears the lent flag.
	 *
	 * <p>
	 * Has no effect if the holder is not lent, i.e., when the connection is closed
	 * during validation or returned more than once.
	 * </p>
	 *
	 * @return true if the holder was lent and is now eligible for reuse; false if
	 *         the holder was not lent and the caller <em>must not</em> return it to
	 *         the pool
	 */
	synchronized boolean usageComplete() {
		if (!lent)
			return false;
		lent = false;

		reaperTask.cancel(false);
		reaperTask = null;

		lastUse = Instant.now();
		usageCount++;
		return true;
	}

	/**
	 * Gets the last time the connection was used.
	 * 
	 * @return last time the connection was used
	 */
	Instant getLastUse() {
		return lastUse;
	}

	/**
	 * Gets the number of times the connection has been used.
	 * 
	 * @return number of times the connection has been used
	 */
	int getUsageCount() {
		return usageCount;
	}

	/**
	 * Validates {@link #pooledConnection} as connected and usable.
	 *
	 * <p>
	 * <em>Must</em> be invoked only while the holder is not lent; closing the
	 * logical connection used for validation fires a {@code connectionClosed}
	 * event that is ignored for that reason.
	 * </p>
	 *
	 * @param validationQuery SQL to execute on the connection, <em>should</em>
	 *                        produce at least one row with a non-null value in the
	 *                        first column
	 * @throws SQLException if the logical connection cannot be established or the
	 *                      validation query fails
	 */
	void validate(String validationQuery) throws SQLException {
		try (final var connection = pooledConnection.getConnection(); //
				final var statement = connection.createStatement(); //
				final var resultSet = statement.executeQuery(validationQuery)) {
			if (!resultSet.next() || resultSet.getObject(1) == null)
				throw new SQLException(
						"Validation query failed to produce a non-null result: " + validationQuery + "; " + this);
		}
	}

}
