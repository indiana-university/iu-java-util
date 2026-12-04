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

import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;

import javax.sql.DataSource;
import javax.sql.XAConnection;

import edu.iu.IuException;
import iu.jdbc.pool.config.IuConnectionPoolConfiguration;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;

/**
 * JTA-aware {@link DataSource} backed by an {@link IuConnectionPool}.
 *
 * <p>
 * Accepts an {@link IuDataSourceIntegration} for hooking into the application's
 * transaction manager and an {@link IuConnectionPoolConfiguration} for tuning
 * pool behavior. The pool is created on construction and closed when
 * {@link #close()} is called; callers are responsible for lifecycle management,
 * typically via a try-with-resources block or a dependency-injection container.
 * </p>
 *
 * <h2>Connection dispatch</h2>
 * <ul>
 * <li><strong>No active JTA transaction</strong> – {@link #getConnection()}
 * checks a connection out of the pool and returns it directly. The caller is
 * responsible for closing the connection, which returns it to the pool.</li>
 * <li><strong>Active JTA transaction (non-XA)</strong> – the first call to
 * {@link #getConnection()} within a transaction checks out a connection,
 * disables auto-commit, sets isolation to
 * {@link Connection#TRANSACTION_SERIALIZABLE}, and registers a JTA
 * {@link Synchronization} that commits on {@code beforeCompletion} and rolls
 * back on {@code afterCompletion} if the transaction did not commit. Subsequent
 * calls within the same transaction return the same connection wrapped in a
 * proxy that silently ignores {@link Connection#close()}, deferring the actual
 * close to the synchronization callback.</li>
 * <li><strong>Active JTA transaction (XA-capable)</strong> – when the pooled
 * connection implements {@link XAConnection}, its
 * {@link javax.transaction.xa.XAResource} is enlisted with the transaction
 * manager. Commit and rollback are driven by the transaction manager; the
 * connection is closed in {@code afterCompletion}.</li>
 * </ul>
 *
 * <h2>Unsupported operations</h2>
 * <p>
 * {@link #getConnection(String, String)}, {@link #setLogWriter(PrintWriter)},
 * {@link #setLoginTimeout(int)}, and {@link #unwrap(Class)} all throw
 * {@link SQLFeatureNotSupportedException}.
 * </p>
 */
public class IuDataSource implements DataSource, AutoCloseable {

	static {
		// ensures getParentLogger() has a Logger instance to manage
		Logger.getLogger(IuDataSource.class.getPackageName());
	}
	private static final Logger LOG = Logger.getLogger(IuDataSource.class.getName());

	private static final ClassLoader CONNECTION_LOADER = Connection.class.getClassLoader();
	private static final Class<?>[] CONNECTION_INTERFACES = new Class<?>[] { Connection.class };

	private final Object connectionKey = new Object();

	private final IuDataSourceIntegration integration;
	private final IuConnectionPoolConfiguration config;
	private final IuConnectionPool connectionPool;

	/**
	 * Constructor.
	 * 
	 * @param integration {@link IuDataSourceIntegration}
	 * @param config      {@link IuConnectionPoolConfiguration}
	 */
	public IuDataSource(IuDataSourceIntegration integration, IuConnectionPoolConfiguration config) {
		this.integration = integration;
		this.config = config;
		this.connectionPool = new IuConnectionPool(integration, config);
	}

	@Override
	public Connection getConnection(String username, String password) throws SQLException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public PrintWriter getLogWriter() throws SQLException {
		return null;
	}

	@Override
	public void setLogWriter(PrintWriter out) throws SQLException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public void setLoginTimeout(int seconds) throws SQLException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public int getLoginTimeout() throws SQLException {
		return (int) config.getLoginTimeout().getSeconds();
	}

	@Override
	public Logger getParentLogger() throws SQLFeatureNotSupportedException {
		return LogManager.getLogManager().getLogger(IuDataSource.class.getPackageName());
	}

	@Override
	public boolean isWrapperFor(Class<?> iface) throws SQLException {
		return false;
	}

	@Override
	public <T> T unwrap(Class<T> iface) throws SQLException {
		throw new SQLFeatureNotSupportedException();
	}

	@Override
	public Connection getConnection() throws SQLException {
		final var transactionSynchronizationRegistry = integration.getTransactionSynchronizationRegistry();
		if (transactionSynchronizationRegistry == null //
				|| transactionSynchronizationRegistry.getTransactionStatus() != Status.STATUS_ACTIVE) {
			final var connection = connectionPool.checkOut().getConnection();
			try {
				return integration.initializeConnection(connection);
			} catch (RuntimeException | Error e) {
				IuException.suppress(e, connection::close);
				throw e;
			}
		}

		final var activeConnection = (Connection) transactionSynchronizationRegistry.getResource(connectionKey);
		if (activeConnection != null)
			return activeConnection;

		final var pooledConnection = connectionPool.checkOut();
		try {
			final var managedConnection = integration.initializeConnection(pooledConnection.getConnection());

			if (pooledConnection instanceof XAConnection xaConnection)
				IuException.unchecked(() -> {
					final var xaResource = xaConnection.getXAResource();
					xaResource.setTransactionTimeout((int) config.getAbandonedConnectionTimeout().getSeconds());
					integration.getTransactionManager().getTransaction().enlistResource(xaResource);
				});
			else {
				managedConnection.setAutoCommit(false);
				managedConnection.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
			}

			transactionSynchronizationRegistry.registerInterposedSynchronization(new Synchronization() {
				@Override
				public void beforeCompletion() {
					if (!(pooledConnection instanceof XAConnection))
						IuException.unchecked(managedConnection::commit);
				}

				@Override
				public void afterCompletion(int status) {
					try {
						if (!(pooledConnection instanceof XAConnection) //
								&& status != Status.STATUS_COMMITTED)
							managedConnection.rollback();
					} catch (SQLException e) {
						LOG.log(Level.WARNING, e, () -> "rollback failed in afterCompletion");
					} finally {
						try {
							managedConnection.close();
						} catch (SQLException e) {
							LOG.log(Level.WARNING, e, () -> "close failed in afterCompletion");
						}
					}
				}
			});

			final var protectedConnection = (Connection) Proxy.newProxyInstance(CONNECTION_LOADER,
					CONNECTION_INTERFACES, (proxy, method, args) -> {
						switch (method.getName()) {
						case "close":
							return null;
						default:
							return IuException.checkedInvocation(() -> method.invoke(managedConnection, args));
						}
					});
			transactionSynchronizationRegistry.putResource(connectionKey, protectedConnection);

			return protectedConnection;
		} catch (SQLException | RuntimeException | Error e) {
			IuException.suppress(e, () -> connectionPool.reuseOrClose(pooledConnection));
			throw e;
		}
	}

	@Override
	public void close() throws SQLException {
		connectionPool.close();
	}

}
