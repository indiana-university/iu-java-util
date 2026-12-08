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
package iu.jdbc.pool.config;

import java.time.Duration;

import javax.sql.CommonDataSource;

import edu.iu.jdbc.pool.IuConnectionPool;

/**
 * Provides application-facing configuration to {@link IuConnectionPool}
 */
public interface IuConnectionPoolConfiguration {

	/**
	 * Gets a human-readable description of this database pool (i.e.
	 * database/username).
	 * 
	 * @return description
	 */
	String getDescription();

	/**
	 * Gets the login timeout.
	 * 
	 * @return login timeout
	 * @see CommonDataSource#getLoginTimeout
	 * @see CommonDataSource#setLoginTimeout(int)
	 */
	default Duration getLoginTimeout() {
		return Duration.ofSeconds(15L);
	}

	/**
	 * Gets the maximum number of connections to maintain in the pool.
	 * 
	 * @return maximum number of connections to maintain in the pool; default: 16
	 */
	default int getMaxSize() {
		return 16;
	}

	/**
	 * Gets the maximum number of times a connection attempt will be retried before
	 * resulting in failure.
	 * 
	 * @return maximum retry count; default: 1
	 */
	default int getMaxRetry() {
		return 1;
	}

	/**
	 * Gets the maximum number of times a single connection can be used before
	 * ejecting from the pool.
	 * 
	 * @return per-connection max reuse count; default: 100
	 */
	default long getMaxConnectionReuseCount() {
		return 100;
	}

	/**
	 * Gets the maximum length of time a single connection can remain open before
	 * ejecting from the pool.
	 * 
	 * @return per-connection max reuse time; default: 15 minutes
	 */
	default Duration getMaxConnectionReuseTime() {
		return Duration.ofMinutes(15L);
	}

	/**
	 * Gets the maximum length of time a connection can be checked out from the pool
	 * before attempting to forcibly close and consider it abandoned.
	 * 
	 * @return abandoned connection timeout interval; default: 30 minutes
	 */
	default Duration getAbandonedConnectionTimeout() {
		return Duration.ofMinutes(30L);
	}

	/**
	 * Gets the number of threads to allocate for reaping abandoned connections.
	 * 
	 * @return number of threads; default: 4
	 */
	default int getAbandonedConnectionThreads() {
		return 4;
	}

	/**
	 * Gets the maximum length of time to wait for all connections to close on
	 * shutdown. Note that the application should attempt to terminate all requests
	 * and complete all transactions prior to shutting down the database pool.
	 * 
	 * @return maximum length of time to wait for all connections to close
	 *         gracefully; default: 30 seconds
	 */
	default Duration getShutdownTimeout() {
		return Duration.ofSeconds(30L);
	}

	/**
	 * Gets the query to use for validating connections on creation and
	 * intermittently before checking out from the pool.
	 * 
	 * @return SQL select statement; <em>must</em> return a single row with a single
	 *         non-null column; may be null (default) to skip query validation
	 */
	default String getValidationQuery() {
		return null;
	}

	/**
	 * Gets the frequency at which to validate connections, when
	 * {@link #getValidationQuery()} returns a non-null value.
	 * 
	 * @return frequency at which to validate connections; default: 15 seconds
	 */
	default Duration getValidationInterval() {
		return Duration.ofSeconds(15L);
	}

}
