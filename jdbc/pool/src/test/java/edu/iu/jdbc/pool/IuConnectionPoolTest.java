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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

import javax.sql.ConnectionEvent;
import javax.sql.ConnectionEventListener;
import javax.sql.PooledConnection;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.postgresql.util.PSQLException;

import edu.iu.IdGenerator;
import edu.iu.IuException;
import edu.iu.IuParallelWorkloadController;
import edu.iu.UnsafeConsumer;
import edu.iu.UnsafeRunnable;
import edu.iu.test.IuTestLogger;
import iu.jdbc.pool.config.IuConnectionPoolConfiguration;

@SuppressWarnings("javadoc")
@ExtendWith(TestDatabase.class)
public class IuConnectionPoolTest {

	private IuPooledConnectionFactory factory;
	private IuConnectionPoolConfiguration config;
	private IuConnectionPool connectionPool;
	private String descr;

	@BeforeEach
	public void setup() {
		descr = IdGenerator.generateId();
		config = mock(IuConnectionPoolConfiguration.class, CALLS_REAL_METHODS);
		when(config.getDescription()).thenReturn(descr);
		factory = mock(IuPooledConnectionFactory.class, CALLS_REAL_METHODS);
		connectionPool = new IuConnectionPool(factory, config);
	}

	@AfterEach
	public void teardown() throws SQLException {
		connectionPool.close();
	}

	@Test
	public void testCloseConnection() throws SQLException {
		final var pc = mock(PooledConnection.class);
		doThrow(SQLException.class).when(pc).close();
		assertThrows(SQLException.class, () -> connectionPool.closePooledConnection(pc));
		assertDoesNotThrow(() -> connectionPool.closePooledConnection(null));
	}

	@Test
	public void testCheckoutAndReuse() throws SQLException {
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc1 = connectionPool.checkOut();
		IuTestLogger.assertExpectedMessages();

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc2 = connectionPool.checkOut();
		IuTestLogger.assertExpectedMessages();

		assertNotSame(pc1, pc2);

		connectionPool.reuseOrClose(pc1);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-reuse:" + descr + ":PT.*");
		final var pc3 = connectionPool.checkOut();
		IuTestLogger.assertExpectedMessages();

		assertSame(pc1, pc3);
		connectionPool.reuseOrClose(pc2);
		connectionPool.reuseOrClose(pc3);
	}

	@Test
	public void testHandleDriverError() throws SQLException {
		when(config.getShutdownTimeout()).thenReturn(Duration.ofMillis(1L));
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc = connectionPool.checkOut();
		IuTestLogger.assertExpectedMessages();

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc2 = connectionPool.checkOut();
		IuTestLogger.assertExpectedMessages();

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc3 = connectionPool.checkOut();
		IuTestLogger.assertExpectedMessages();

		pc.close();
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-error:" + descr + ":.*",
				PSQLException.class);
		assertThrows(SQLException.class, pc::getConnection);

		connectionPool.reuseOrClose(pc2);
		connectionPool.reuseOrClose(pc3);

		pc2.close();
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-error:" + descr + ":.*",
				PSQLException.class);
		assertThrows(SQLException.class, pc2::getConnection);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-reuse:" + descr + ":PT.*");
		assertSame(pc3, connectionPool.checkOut());
		connectionPool.reuseOrClose(pc3);
	}

	@Test
	public void testCheckoutAndWait() throws SQLException, InterruptedException, TimeoutException {
		when(config.getMaxSize()).thenReturn(2);
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());

		IuTestLogger.allow(IuConnectionPool.class.getName(), Level.FINE);
		final UnsafeRunnable use = () -> {
			final var pc = connectionPool.checkOut();
			Thread.sleep(1000L);
			connectionPool.reuseOrClose(pc);
		};

		IuTestLogger.allow(IuParallelWorkloadController.class.getName(), Level.CONFIG);
		final var c = new IuParallelWorkloadController(descr, 8, Duration.ofSeconds(15));
		for (var i = 0; i < 5; i++)
			c.apply(task -> use.run());
		assertDoesNotThrow(c::await);
		c.close();
	}

	@Test
	public void testRecoverFromInvalidConnection() throws SQLException, InterruptedException, TimeoutException {
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		when(config.getValidationQuery()).thenReturn("this is bad sql", "select 1");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-recoverable;.*",
				PSQLException.class);
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc = connectionPool.checkOut();
		Throwable error = null;
		try {
			try (final var c = pc.getConnection(); //
					final var s = c.prepareStatement("select 1"); //
					final var rs = s.executeQuery()) {
				assertTrue(rs.next());
				assertEquals(1, rs.getInt(1));
				assertFalse(rs.next());
			} catch (Throwable e) {
				error = e;
			}
		} finally {
			try {
				connectionPool.reuseOrClose(pc);
			} catch (Throwable e) {
				if (error != null)
					e.addSuppressed(error);
				throw e;
			}
		}
	}

	@Test
	public void testCheckoutError() throws SQLException {
		when(factory.createPooledConnection()).thenThrow(SQLException.class);
		final var error = assertThrows(SQLException.class, connectionPool::checkOut);
		assertTrue(error.getMessage().startsWith("jdbc-pool-fail: attempt=2, "), error::getMessage);
		assertInstanceOf(SQLException.class, error.getCause());
	}

	@Test
	public void testCheckoutTimeout() throws SQLException {
		when(config.getLoginTimeout()).thenReturn(Duration.ofSeconds(1L));
		when(factory.createPooledConnection()).then(i -> {
			Thread.sleep(2000L);
			return TestDatabase.dataSource.getPooledConnection();
		});
		final var error = assertThrows(SQLException.class, connectionPool::checkOut);
		assertTrue(error.getMessage().startsWith("jdbc-pool-fail: attempt=1, "), error::getMessage);
		assertInstanceOf(SQLException.class, error.getCause());
	}

	@Test
	public void testCheckoutClosed() throws SQLException {
		connectionPool.close();
		final var error = assertThrows(SQLException.class, connectionPool::checkOut);
		assertTrue(error.getMessage().startsWith("jdbc-pool-fail: attempt=0, "), error::getMessage);
	}

	@Test
	public void testCheckoutClosedWait() throws SQLException, InterruptedException {
		when(config.getMaxSize()).thenReturn(1);
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.allow(IuConnectionPool.class.getName(), Level.FINE);
		final var pc = connectionPool.checkOut();
		final var checkout = new Thread() {
			PooledConnection result;
			Throwable error;

			@Override
			public void run() {
				try {
					result = connectionPool.checkOut();
				} catch (Throwable e) {
					error = e;
				}
			}
		};
		checkout.start();
		awaitParked(checkout);

		final var close = new Thread() {
			Throwable error;

			@Override
			public void run() {
				try {
					connectionPool.close();
				} catch (Throwable e) {
					error = e;
				}
			}
		};
		close.start();
		awaitParked(close);

		connectionPool.reuseOrClose(pc);
		checkout.join(10_000L);
		close.join(10_000L);
		assertFalse(checkout.isAlive());
		assertFalse(close.isAlive());
		assertNull(checkout.result);
		final var error = assertInstanceOf(SQLException.class, checkout.error);
		assertTrue(error.getMessage().startsWith("jdbc-pool-fail: attempt=1, "), error::getMessage);
		assertNull(close.error, () -> {
			throw IuException.unchecked(close.error);
		});
	}

	private static void awaitParked(Thread thread) {
		final var expires = System.nanoTime() + Duration.ofSeconds(10L).toNanos();
		while (thread.getState() != Thread.State.WAITING //
				&& thread.getState() != Thread.State.TIMED_WAITING) {
			assertTrue(System.nanoTime() < expires, () -> thread + " did not park");
			Thread.onSpinWait();
		}
	}

	@Test
	public void testRetireTimeout() throws SQLException, InterruptedException {
		when(config.getMaxConnectionReuseTime()).thenReturn(Duration.ofSeconds(1L));
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc1 = connectionPool.checkOut();
		connectionPool.reuseOrClose(pc1);
		Thread.sleep(1000L);
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE,
				"jdbc-pool-retire-timeout:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc2 = connectionPool.checkOut();
		connectionPool.reuseOrClose(pc2);
		assertNotSame(pc1, pc2);
	}

	@Test
	public void testRevalidateTimeout() throws SQLException, InterruptedException {
		when(config.getValidationInterval()).thenReturn(Duration.ofSeconds(2L));
		when(config.getValidationQuery()).thenReturn("select 1");
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		final var pc1 = connectionPool.checkOut();
		connectionPool.reuseOrClose(pc1);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-reuse:" + descr + ":PT.*");
		assertSame(pc1, connectionPool.checkOut());
		connectionPool.reuseOrClose(pc1);
		Thread.sleep(2000L);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-reuse:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		assertSame(pc1, connectionPool.checkOut());
		connectionPool.reuseOrClose(pc1);
	}

	@Test
	public void testAbandoned() throws SQLException, InterruptedException {
		when(config.getAbandonedConnectionTimeout()).thenReturn(Duration.ofSeconds(1L));
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc = connectionPool.checkOut();
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO,
				"jdbc-pool-abandoned:" + descr + ":" + pc + " IuConnectionPool .*");
		Thread.sleep(2000L);
		assertThrows(SQLException.class, pc::getConnection);
	}

	@Test
	public void testCloseOrphanedConnection() throws SQLException, InterruptedException {
		final var pc = TestDatabase.dataSource.getPooledConnection();
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO,
				"jdbc-pool-orphan:" + descr + ":" + pc + " " + connectionPool);
		connectionPool.reuseOrClose(pc);
		assertThrows(SQLException.class, pc::getConnection);
	}

	@Test
	public void testCloseConnectionAfterPoolClose() throws SQLException, InterruptedException {
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc = connectionPool.checkOut();

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-retire:" + descr + ":1 .*");
		final var t = new Thread() {
			Throwable error;

			@Override
			public void run() {
				try {
					Thread.sleep(1000L);
					connectionPool.reuseOrClose(pc);
				} catch (Throwable e) {
					error = e;
				}
			}
		};
		t.start();
		connectionPool.close();
		t.join(1000L);
		assertFalse(t.isAlive());
		assertNull(t.error, () -> {
			throw IuException.unchecked(t.error);
		});
	}

	@Test
	public void testRetireCount() throws SQLException, InterruptedException {
		when(config.getMaxConnectionReuseCount()).thenReturn(2L);
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc = connectionPool.checkOut();
		connectionPool.reuseOrClose(pc);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-reuse:" + descr + ":PT.*");
		assertSame(pc, connectionPool.checkOut());

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-retire:" + descr + ":2 .*");
		connectionPool.reuseOrClose(pc);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc2 = connectionPool.checkOut();
		assertNotSame(pc, pc2);
		connectionPool.reuseOrClose(pc2);
	}

	@Test
	public void testCloseAfterShutdown() throws SQLException, InterruptedException {
		when(config.getShutdownTimeout()).thenReturn(Duration.ofMillis(1L));
		when(factory.createPooledConnection()).then(i -> TestDatabase.dataSource.getPooledConnection());
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		final var pc = connectionPool.checkOut();
		assertThrows(IllegalStateException.class, connectionPool::close);
		assertThrows(SQLException.class, pc::getConnection);
	}

	/**
	 * Stub {@link PooledConnection} that notifies registered listeners as a real
	 * driver does: closing a logical connection fires
	 * {@link ConnectionEventListener#connectionClosed(ConnectionEvent)}.
	 */
	private static class StubPooledConnection {
		final List<ConnectionEventListener> listeners = new CopyOnWriteArrayList<>();
		final PooledConnection pooledConnection = mock(PooledConnection.class);
		final Connection connection = mock(Connection.class);
		final Statement statement = mock(Statement.class);
		final ResultSet resultSet = mock(ResultSet.class);

		StubPooledConnection(UnsafeConsumer<StubPooledConnection> onQuery) throws SQLException {
			doAnswer(i -> listeners.add(i.getArgument(0))).when(pooledConnection).addConnectionEventListener(any());
			doAnswer(i -> listeners.remove(i.getArgument(0))).when(pooledConnection)
					.removeConnectionEventListener(any());
			when(pooledConnection.getConnection()).thenReturn(connection);
			doAnswer(i -> {
				fireClosed();
				return null;
			}).when(connection).close();
			when(connection.createStatement()).thenReturn(statement);
			when(statement.executeQuery("select 1")).then(i -> {
				onQuery.accept(this);
				return resultSet;
			});
			when(resultSet.next()).thenReturn(true, false);
			when(resultSet.getObject(1)).thenReturn(1);
		}

		void fireClosed() {
			final var event = new ConnectionEvent(pooledConnection);
			listeners.forEach(l -> l.connectionClosed(event));
		}

		void fireError(SQLException e) {
			final var event = new ConnectionEvent(pooledConnection, e);
			listeners.forEach(l -> l.connectionErrorOccurred(event));
		}
	}

	private void assertPoolState(int open, int reusable) {
		final var state = connectionPool.toString();
		assertTrue(state.contains("openConnections=" + open + ","), state);
		assertTrue(state.contains("reusableConnections=" + reusable + ","), state);
	}

	@Test
	public void testValidationDoesNotReturnConnectionToPool() throws Throwable {
		when(config.getValidationQuery()).thenReturn("select 1");
		final var stub1 = new StubPooledConnection(s -> {
		});
		final var stub2 = new StubPooledConnection(s -> {
		});
		when(factory.createPooledConnection()).thenReturn(stub1.pooledConnection, stub2.pooledConnection);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		final var pc1 = connectionPool.checkOut();
		assertSame(stub1.pooledConnection, pc1);
		assertPoolState(1, 0);
		IuTestLogger.assertExpectedMessages();

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		final var pc2 = connectionPool.checkOut();
		assertSame(stub2.pooledConnection, pc2);
		assertPoolState(2, 0);
		IuTestLogger.assertExpectedMessages();

		// borrower closes logical connection: returned once, reused without
		// revalidation inside the validation interval
		stub1.fireClosed();
		assertPoolState(2, 1);
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-reuse:" + descr + ":PT.*");
		assertSame(pc1, connectionPool.checkOut());
		assertPoolState(2, 0);

		// duplicate return of a connection that is no longer lent is ignored
		stub1.fireClosed();
		stub1.fireClosed();
		assertPoolState(2, 1);
		stub2.fireClosed();
		assertPoolState(2, 2);
		verify(stub1.pooledConnection, never()).close();
		verify(stub2.pooledConnection, never()).close();
	}

	@Test
	public void testValidationAtReuseCountLimit() throws Throwable {
		when(config.getValidationQuery()).thenReturn("select 1");
		when(config.getMaxConnectionReuseCount()).thenReturn(1L);
		final var stub = new StubPooledConnection(s -> {
		});
		when(factory.createPooledConnection()).thenReturn(stub.pooledConnection);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		assertSame(stub.pooledConnection, connectionPool.checkOut());
		verify(stub.pooledConnection, never()).close();
		assertPoolState(1, 0);
		IuTestLogger.assertExpectedMessages();

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-retire:" + descr + ":1 .*");
		stub.fireClosed();
		verify(stub.pooledConnection).close();
		assertPoolState(0, 0);
	}

	@Test
	public void testValidationFailureDiscardsConnection() throws Throwable {
		when(config.getValidationQuery()).thenReturn("select 1");
		final var bad = new StubPooledConnection(s -> {
			throw new SQLException("bad");
		});
		final var good = new StubPooledConnection(s -> {
		});
		when(factory.createPooledConnection()).thenReturn(bad.pooledConnection, good.pooledConnection);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-recoverable;.*",
				SQLException.class);
		assertSame(good.pooledConnection, connectionPool.checkOut());
		verify(bad.pooledConnection, atLeastOnce()).close();
		assertTrue(bad.listeners.isEmpty());
		assertPoolState(1, 0);
		good.fireClosed();
		assertPoolState(1, 1);
	}

	@Test
	public void testErrorEventDuringValidation() throws Throwable {
		when(config.getValidationQuery()).thenReturn("select 1");
		final var bad = new StubPooledConnection(s -> {
			final var e = new SQLException("fatal");
			s.fireError(e);
			throw e;
		});
		final var good = new StubPooledConnection(s -> {
		});
		when(factory.createPooledConnection()).thenReturn(bad.pooledConnection, good.pooledConnection);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-error:" + descr + ":.*",
				SQLException.class);
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-recoverable;.*",
				SQLException.class);
		assertSame(good.pooledConnection, connectionPool.checkOut());
		verify(bad.pooledConnection, atLeastOnce()).close();
		assertTrue(bad.listeners.isEmpty());
		assertPoolState(1, 0);
		good.fireClosed();
		assertPoolState(1, 1);
	}

	@Test
	public void testErrorEventDuringSuccessfulValidation() throws Throwable {
		when(config.getValidationQuery()).thenReturn("select 1");
		final var bad = new StubPooledConnection(s -> s.fireError(new SQLException("fatal")));
		final var good = new StubPooledConnection(s -> {
		});
		when(factory.createPooledConnection()).thenReturn(bad.pooledConnection, good.pooledConnection);

		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-error:" + descr + ":.*",
				SQLException.class);
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINE, "jdbc-pool-open:" + descr + ":PT.*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.FINER, "jdbc-pool-valid:" + descr + ".*");
		IuTestLogger.expect(IuConnectionPool.class.getName(), Level.INFO, "jdbc-pool-recoverable;.*",
				SQLException.class);
		assertSame(good.pooledConnection, connectionPool.checkOut());
		verify(bad.pooledConnection, atLeastOnce()).close();
		assertTrue(bad.listeners.isEmpty());
		assertPoolState(1, 0);
		good.fireClosed();
		assertPoolState(1, 1);
	}

	@Test
	public void testErrorOnClose() throws SQLException, InterruptedException {
		doThrow(SQLException.class).when(factory).onShutdown();
		assertThrows(SQLException.class, connectionPool::close);
	}

}
