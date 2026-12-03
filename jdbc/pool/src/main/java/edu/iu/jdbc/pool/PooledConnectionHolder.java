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
 */
class PooledConnectionHolder {

	/** {@link PooledConnection} instance. */
	final PooledConnection pooledConnection;

	/** {@link Instant} the connection was initiated. */
	final Instant initiated;

	private volatile Instant lastUse;
	private volatile int usageCount;
	private volatile ScheduledFuture<?> reaperTask;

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
	 * Invoked when a connection is checked out from the pool.
	 * 
	 * @param reaperTask abandoned connection reaper task to be canceled by
	 *                   {@link #usageComplete()}
	 */
	void usageStarted(ScheduledFuture<?> reaperTask) {
		this.reaperTask = reaperTask;
	}

	/**
	 * Increments the number of times the connection has been used, and sets the
	 * last usage time to the current time.
	 */
	synchronized void usageComplete() {
		final var reaperTask = this.reaperTask;
		this.reaperTask = null;
		if (reaperTask != null)
			reaperTask.cancel(false);

		lastUse = Instant.now();
		usageCount++;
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
