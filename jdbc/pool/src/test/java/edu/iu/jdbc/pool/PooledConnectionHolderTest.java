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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;

import javax.sql.PooledConnection;

import org.junit.jupiter.api.Test;

import edu.iu.IdGenerator;

@SuppressWarnings("javadoc")
public class PooledConnectionHolderTest {

	@Test
	public void testUsage() {
		final var pooledConnection = mock(PooledConnection.class);
		final var initTime = Instant.now();
		final var holder = new PooledConnectionHolder(pooledConnection, initTime);
		assertEquals(0, holder.getUsageCount());
		assertNull(holder.getLastUse());

		assertFalse(holder.usageComplete());
		assertEquals(0, holder.getUsageCount());
		assertNull(holder.getLastUse());

		final var reaperTask = mock(ScheduledFuture.class);
		holder.usageStarted(reaperTask);

		assertTrue(holder.usageComplete());
		assertEquals(1, holder.getUsageCount());
		assertFalse(holder.getLastUse().isBefore(initTime));
		verify(reaperTask).cancel(false);

		assertFalse(holder.usageComplete());
		assertEquals(1, holder.getUsageCount());
		verify(reaperTask).cancel(false);
	}

	@Test
	public void testValidateSuccess() throws SQLException {
		final var validationQuery = IdGenerator.generateId();
		final var pooledConnection = mock(PooledConnection.class);
		final var connection = mock(Connection.class);
		final var statement = mock(Statement.class);
		final var resultSet = mock(ResultSet.class);
		when(resultSet.next()).thenReturn(true, false);
		when(resultSet.getObject(1)).thenReturn(new Object());
		when(statement.executeQuery(validationQuery)).thenReturn(resultSet);
		when(connection.createStatement()).thenReturn(statement);
		when(pooledConnection.getConnection()).thenReturn(connection);

		final var initTime = Instant.now();
		final var holder = new PooledConnectionHolder(pooledConnection, initTime);
		assertDoesNotThrow(() -> holder.validate(validationQuery));
	}

	@Test
	public void testValidateEmptyResultSet() throws SQLException {
		final var validationQuery = IdGenerator.generateId();
		final var pooledConnection = mock(PooledConnection.class);
		final var connection = mock(Connection.class);
		final var statement = mock(Statement.class);
		final var resultSet = mock(ResultSet.class);
		when(statement.executeQuery(validationQuery)).thenReturn(resultSet);
		when(connection.createStatement()).thenReturn(statement);
		when(pooledConnection.getConnection()).thenReturn(connection);

		final var initTime = Instant.now();
		final var holder = new PooledConnectionHolder(pooledConnection, initTime);
		assertThrows(SQLException.class, () -> holder.validate(validationQuery));
	}

	@Test
	public void testValidateNullColumn() throws SQLException {
		final var validationQuery = IdGenerator.generateId();
		final var pooledConnection = mock(PooledConnection.class);
		final var connection = mock(Connection.class);
		final var statement = mock(Statement.class);
		final var resultSet = mock(ResultSet.class);
		when(resultSet.next()).thenReturn(true, false);
		when(statement.executeQuery(validationQuery)).thenReturn(resultSet);
		when(connection.createStatement()).thenReturn(statement);
		when(pooledConnection.getConnection()).thenReturn(connection);

		final var initTime = Instant.now();
		final var holder = new PooledConnectionHolder(pooledConnection, initTime);
		assertThrows(SQLException.class, () -> holder.validate(validationQuery));
	}

}
