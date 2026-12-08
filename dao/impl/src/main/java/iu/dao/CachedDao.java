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
package iu.dao;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import edu.iu.IuException;
import edu.iu.IuRefreshableCache;
import edu.iu.IuRefreshableCacheConfiguration;
import edu.iu.IuRefreshableCacheHint;
import edu.iu.dao.IuDao;
import edu.iu.dao.IuSqlBuilder;
import edu.iu.dao.SqlQuery;
import edu.iu.dao.SqlStatement;
import edu.iu.dao.TableDefinition;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.NonUniqueResultException;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.TransactionSynchronizationRegistry;

/**
 * Adds a process-wide read cache to a {@link IuDao}.
 *
 * <h2>Two caches that never overlap</h2>
 *
 * <p>
 * The delegate keeps its own read cache, scoped to the transaction it was read
 * in. This one is scoped to the process. They are consulted in different
 * situations and never both answer the same read:
 * </p>
 *
 * <dl>
 * <dt>inside a transaction</dt>
 * <dd>The read is delegated, so it is answered by the transaction's own cache
 * or by the database — never by this one. A transaction sees its own writes and
 * a consistent view of everything else, and a value published by some other
 * caller could honor neither. Any status other than
 * {@link Status#STATUS_NO_TRANSACTION} counts, so a transaction marked
 * rollback-only, or one completing, is still not answered from here.</dd>
 * <dt>outside a transaction</dt>
 * <dd>The read is answered by this cache, which resolves a miss on a pooled
 * thread. That thread is in no transaction, so the delegate reads through to
 * the database and its own cache stays out of the way.</dd>
 * <dt>observed</dt>
 * <dd>A read made with {@code observe} set, which is how a read that a write
 * will be based on asks for the row as stored now, is delegated as a
 * transactional read is, and contributes its value the same way.</dd>
 * </dl>
 *
 * <p>
 * A transactional read is still worth something to this cache: it has already
 * paid for a value a later non-transactional reader would have to fetch again.
 * It is therefore <em>injected</em> once the transaction commits, which costs
 * no additional query.
 * </p>
 *
 * <h2>How a load is keyed</h2>
 *
 * <p>
 * A write names the row it wrote by the entity's mapped primary-key values,
 * prepared for SQL binding. A load is keyed the same way, regardless of how the
 * caller spelled its parameters: each parameter is resolved as a property or
 * column name, converted to the member's type and prepared exactly as a write
 * prepares it, so a load by an {@code Integer} for a {@code long} key, by a
 * column name, or by a {@link java.net.URI}'s text is invalidated by a write to
 * that row. Parameters that do not name exactly the primary key, or whose value
 * cannot be brought to that form, are cached as a generated query instead, and
 * every write of the type discards those.
 * </p>
 *
 * <p>
 * A load that finds no row is cached too, as an empty result, and answered with
 * {@link EntityNotFoundException}. Absence is an answer rather than a failure,
 * so it is neither retried as an outage nor served stale behind one; a write
 * that creates the row republishes it under the same key.
 * </p>
 *
 * <h2>Why everything waits for the commit</h2>
 *
 * <p>
 * Invalidations and injections are both buffered and applied from
 * {@link Synchronization#afterCompletion(int)}, only on
 * {@link Status#STATUS_COMMITTED}. Publishing either one earlier would be wrong
 * in a different way.
 * </p>
 *
 * <p>
 * Only an {@link Status#STATUS_ACTIVE active} transaction buffers. In any other
 * transactional status — marked rollback-only, or already completing — an
 * injection is dropped, since what it carries may never be committed, and an
 * invalidation is raised at once, since discarding an entry is never wrong:
 * the worst it costs is one more read.
 * </p>
 *
 * <p>
 * A write that fails also discards what it was about, at once and whether or
 * not a transaction is active. A delete or update that found no row is the
 * usual reason, and the entry that led the caller to attempt it is exactly the
 * one that should not be served again.
 * </p>
 *
 * <p>
 * An invalidation raised before its write commits discards entries that a
 * concurrent reader immediately repopulates from the state being replaced,
 * leaving the value the write was meant to supersede in place until it expires.
 * An injection published before commit exposes uncommitted state, and exposes a
 * value that never existed at all if the transaction rolls back.
 * </p>
 *
 * <p>
 * Deferring both also settles the case of a transaction that reads a row it has
 * itself written: at commit, the value it read <em>is</em> the committed one.
 * </p>
 *
 * <h2>Sequence marks</h2>
 *
 * <p>
 * A value read inside a transaction is published long after it was read, so it
 * carries the {@link IuRefreshableCache#mark() mark} taken before the read
 * rather than being stamped at publication. An invalidation raised in between
 * therefore still discards it, instead of being ordered behind a value it
 * predates.
 * </p>
 *
 * <p>
 * A write republishing the row it just wrote wants the opposite order, so it
 * takes its mark <em>after</em> raising its own invalidation. Inside an active
 * transaction that invalidation is not raised until commit, so the
 * republication's mark is taken at commit too, after every buffered
 * invalidation has been raised. A mark taken at the write would predate the
 * reads other threads make while the transaction is open, and a row one of them
 * cached as it stood before the write would then outrank the republication.
 * </p>
 *
 * <h2>What a read publishes</h2>
 *
 * <p>
 * A search publishes each row it read as a load of that row's own primary key,
 * so a search populates the individual lookups for free. This needs no
 * declaration: the {@code @Id} mapping already states which columns identify a
 * row, and {@link IuSqlBuilder#getPrimaryKeyProperties(Class)} reads it.
 * </p>
 *
 * <p>
 * Publication is skipped for any row whose mapped key is not fully resolved, so
 * a projection that omits an id column, or an entity that declares no key,
 * publishes nothing rather than publishing a row under a key no load would have
 * produced.
 * </p>
 *
 * <h2>Nothing cached is ever handed out</h2>
 *
 * <p>
 * An uncached DAO materializes a fresh row for every read, so an application
 * may modify what it reads. A cache would otherwise break that: it answers
 * every reader with the one instance it holds, and a reader that modified it
 * would be modifying what the next reader is about to receive.
 * </p>
 *
 * <p>
 * So rows are {@link DaoCopy copied} at both boundaries. A read copies on the
 * way out. A read or write that publishes a row the caller also holds copies on
 * the way in, at the moment of the call rather than at commit, since the caller
 * may go on modifying it in between.
 * </p>
 *
 * <p>
 * An entity mapped as an <strong>interface</strong> pays none of this. Its rows
 * materialize as immutable proxies over the values they were read with, so both
 * the rows and the unmodifiable list holding them are shared as they stand, and
 * one instance serves every reader. Mapping an entity as an interface is the
 * cheapest way to cache it, and the difference grows with the size of the
 * result.
 * </p>
 *
 * <h2>Queries and statements the caller drives</h2>
 *
 * <p>
 * The {@code get*} family hands back an unexecuted operation rather than a
 * result, so there is nothing to cache at the moment of the call. Each is
 * wrapped instead, and acts when the caller runs it.
 * </p>
 *
 * <dl>
 * <dt>{@link #getBeanQuery(Class, Map)} and its siblings</dt>
 * <dd>Read the cursor once into a list, publish every row as a load of its own
 * key, and answer from the list thereafter. These are generated from the entity
 * mapping and select its full column list, so each row is the same complete
 * entity a load would have produced.</dd>
 * <dt>{@link #getQuery(Class, String, Iterable)} and
 * {@link #getFactoryQuery(java.util.function.Function, String, Iterable)}</dt>
 * <dd>Read once into a list and answer from it, but publish nothing. The SQL is
 * the caller's, so a row may be a partial projection, or carry no entity at
 * all.</dd>
 * <dt>{@link #getBeanUpdate(Object)}, {@link #getBeanInsert(Object)} and
 * {@link #getBeanDelete(Object)}</dt>
 * <dd>Invalidate the entity type and the row's own key when executed, on the
 * same terms as {@link #saveBean(Object)} but without republishing.</dd>
 * <dt>{@link #getStatement(String, Iterable)}</dt>
 * <dd>Passed through untouched. Raw SQL names neither an entity type nor a row,
 * so there is nothing to invalidate by; {@link IuDao}'s standing instruction to
 * call {@link #clear()} after modifying rows by other means still applies, and
 * here it applies to a process-wide cache rather than a transaction-scoped
 * one.</dd>
 * </dl>
 *
 * <p>
 * Reading a cursor to exhaustion is what allows a query to publish the rows it
 * carried, and it is also the one place this layer changes a caller's memory
 * profile: {@link SqlQuery#getResults(int)} still pages, but over rows that
 * have already been materialized. A result set too large to hold in memory
 * therefore needs a DAO built without a refresh TTL, where every operation is
 * passed through unwrapped.
 * </p>
 */
final class CachedDao implements IuDao {

	private static final Logger LOG = Logger.getLogger(CachedDao.class.getName());

	/**
	 * Work one transaction has buffered for its own commit.
	 *
	 * <p>
	 * Ordered: invalidations are raised before injections, so a row republished by
	 * a write is not discarded by that same write's invalidation. An injection of a
	 * read carries the mark taken before the read; a write's republication takes
	 * its mark when it runs, after the invalidations.
	 * </p>
	 */
	private static final class Pending {
		private final List<IuRefreshableCacheHint<DaoKey, List<?>>> invalidations = new ArrayList<>();
		private final List<Runnable> injections = new ArrayList<>();
	}

	private final IuDao delegate;
	private final IuSqlBuilder sqlBuilder;
	private final BiFunction<Class<?>, Map<String, ?>, Map<String, Object>> loadKey;
	private final TransactionManager transactionManager;
	private final TransactionSynchronizationRegistry transactionSynchronizationRegistry;
	private final Supplier<IuRefreshableCacheConfiguration> config;
	private final IuRefreshableCache<DaoKey, List<?>> cache;

	/**
	 * Constructor.
	 *
	 * @param delegate                           DAO to read and write through
	 * @param sqlBuilder                         builder the delegate generates
	 *                                           statements with, used here to read
	 *                                           an entity's mapped primary key
	 * @param loadKey                            brings key parameters to the
	 *                                           canonical form a load is cached
	 *                                           under, answering null when they do
	 *                                           not name exactly the primary key;
	 *                                           see
	 *                                           {@link IuSqlBuilderImpl#canonicalKey(Class, Map)}
	 * @param transactionManager                 transaction manager, for detecting
	 *                                           an active transaction
	 * @param transactionSynchronizationRegistry transaction resource registry, for
	 *                                           buffering work until commit
	 * @param config                             supplies the cache configuration in
	 *                                           effect; no configuration or a null
	 *                                           refresh TTL leaves this layer inert
	 */
	CachedDao(IuDao delegate, IuSqlBuilder sqlBuilder, BiFunction<Class<?>, Map<String, ?>, Map<String, Object>> loadKey,
			TransactionManager transactionManager, TransactionSynchronizationRegistry transactionSynchronizationRegistry,
			Supplier<IuRefreshableCacheConfiguration> config) {
		this.delegate = Objects.requireNonNull(delegate, "delegate");
		this.sqlBuilder = Objects.requireNonNull(sqlBuilder, "sqlBuilder");
		this.loadKey = Objects.requireNonNull(loadKey, "loadKey");
		this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
		this.transactionSynchronizationRegistry = Objects.requireNonNull(transactionSynchronizationRegistry,
				"transactionSynchronizationRegistry");

		this.config = Objects.requireNonNull(config, "config");
		this.cache = new IuRefreshableCache<>(config, this::resolve, this::cacheHint);
	}

	/**
	 * Determines whether the configuration in effect enables caching.
	 *
	 * <p>
	 * No configuration, or a configuration with a null refresh TTL, leaves this
	 * layer inert rather than merely empty: reads are delegated on the calling
	 * thread, exactly as they would be without it, so enabling the layer without
	 * configuring it changes nothing a caller can observe — not the thread a read
	 * runs on, and not the interval it is bounded by.
	 * </p>
	 *
	 * @return true if reads should be resolved through the cache
	 */
	private boolean caching() {
		final var config = this.config.get();
		if (config == null)
			return false;
		else
			return config.getRefreshTtl() != null;
	}

	/**
	 * Resolves a cache miss, on a pooled thread and therefore in no transaction.
	 *
	 * <p>
	 * A load that finds no row resolves to an empty list rather than failing: the
	 * absence is a successful answer, and treating it as a failed refresh would
	 * keep serving the row it replaced.
	 * </p>
	 *
	 * @param key cache key
	 * @return single-element list for a load that found its row or an exists
	 *         probe; empty for a load that found none; matching rows for a search
	 *         or query
	 * @throws Exception if the read fails
	 */
	private List<?> resolve(DaoKey key) throws Exception {
		if (key.isLoad())
			try {
				return Collections.singletonList(delegate.loadBean(key.type(), key.parameters()));
			} catch (EntityNotFoundException e) {
				return Collections.emptyList();
			}
		else if (key.isQuery())
			if (key.where() != null)
				if (key.order() != null)
					return delegate.getBeanQuery(key.type(), key.where(), key.order(), key.args()).getResults();
				else
					return delegate.getBeanQuery(key.type(), key.where(), key.args()).getResults();
			else
				return delegate.getBeanQuery(key.type(), key.parameters()).getResults();
		else if (key.isSql())
			return delegate.getQuery(key.type(), key.sql(), key.args()).getResults();
		else if (key.isExists())
			if (key.sql() != null)
				return Collections.singletonList(delegate.exists(key.sql(), key.args()));
			else if (key.where() != null)
				return Collections.singletonList(delegate.exists(key.type(), key.where(), key.args()));
			else
				return Collections.singletonList(delegate.exists(key.type(), key.parameters()));
		else
			return delegate.searchBeans(key.type(), key.parameters(), false, key.maxResults());
	}

	/**
	 * Supplies the hint for a cached read.
	 *
	 * <p>
	 * Reads never invalidate. A search or generated bean query declares the rows it
	 * read as loads of their own keys; a load and a raw SQL query use the default
	 * hint, because raw SQL can project only part of an entity or something other
	 * than an entity altogether. An exists probe caches only its boolean answer, so
	 * there are no rows to inspect.
	 * </p>
	 *
	 * @param key cache key
	 * @return cache hint
	 */
	private IuRefreshableCacheHint<DaoKey, List<?>> cacheHint(DaoKey key) {
		if (key.isLoad() || key.isSql() || key.isExists())
			return IuRefreshableCacheHint.useDefaults();
		else
			return new IuRefreshableCacheHint<DaoKey, List<?>>() {
				@Override
				public Map<DaoKey, List<?>> inspect(List<?> rows) {
					return embedded(key.type(), rows);
				}
			};
	}

	/**
	 * Reads the rows of a search as loads of their own primary keys.
	 *
	 * <p>
	 * {@link IuDao#searchBeans(Class, Map, boolean, int)} answers with an empty
	 * list rather than null, and materializes every row it returns, so a search
	 * that matched nothing needs no guard of its own: it publishes nothing.
	 * </p>
	 *
	 * @param type entity type the rows were read as
	 * @param rows rows read
	 * @return published entries, empty when the rows carry no resolvable key
	 */
	private Map<DaoKey, List<?>> embedded(Class<?> type, List<?> rows) {
		final Map<DaoKey, List<?>> published = new LinkedHashMap<>();
		for (final var row : rows) {
			final var parameters = primaryKeyParameters(row, type);
			if (parameters != null)
				published.put(DaoKey.load(type, parameters), Collections.singletonList(row));
		}
		return published;
	}

	/**
	 * Reads an entity's mapped primary-key values into a query-parameter map.
	 *
	 * <p>
	 * Returns null when the entity declares no key, or when any key value is
	 * absent: a row read without its own identity cannot be published as a load of
	 * it. A value that cannot be read at all, or that cannot be brought to the
	 * canonical form a load is keyed by, is treated the same way rather than
	 * failing the read that carried it.
	 * </p>
	 *
	 * @param entity entity instance
	 * @param type   entity type
	 * @return canonical key parameters, as a load of the row is keyed by; null when
	 *         the key is not fully resolved
	 */
	private Map<String, Object> primaryKeyParameters(Object entity, Class<?> type) {
		try {
			final Map<String, Object> parameters = new LinkedHashMap<>();
			for (final var property : sqlBuilder.getPrimaryKeyProperties(type)) {
				final var value = sqlBuilder.getForSql(entity, property);
				if (value == null)
					return null;
				parameters.put(property, value);
			}

			return parameters.isEmpty() ? null : loadKey.apply(type, parameters);
		} catch (RuntimeException e) {
			LOG.log(Level.FINE, e, () -> "Unable to read the mapped key of " + type.getName() + "; not published");
			return null;
		}
	}

	/**
	 * Reads the transaction status of the calling thread.
	 *
	 * @return transaction status
	 */
	private int status() {
		return IuException.unchecked(transactionManager::getStatus);
	}

	/**
	 * Determines whether the calling thread is in a transaction, in any status.
	 *
	 * <p>
	 * A transaction marked rollback-only, or one completing, is still a
	 * transaction: its reads must not be answered by a cache that could not honor
	 * its own writes, and what it reads must not be published before its outcome
	 * is known.
	 * </p>
	 *
	 * @return true unless no transaction is associated with the thread
	 */
	private boolean transactional() {
		return status() != Status.STATUS_NO_TRANSACTION;
	}

	/**
	 * Gets the work buffered by the transaction on the calling thread, registering
	 * the synchronization that applies it on first use.
	 *
	 * <p>
	 * Keyed by this instance rather than by a value shared across every
	 * {@code CachedDao}, so two instances participating in the same transaction
	 * each hold their own buffered work: a shared key would have the second
	 * instance registered reuse the first's {@link Pending}, and the first
	 * instance's invalidations would apply against the second's cache while the
	 * second's own cache went stale.
	 * </p>
	 *
	 * @return buffered work
	 */
	private Pending pending() {
		var pending = (Pending) transactionSynchronizationRegistry.getResource(this);
		if (pending != null)
			return pending;

		final var registered = new Pending();
		transactionSynchronizationRegistry.putResource(this, registered);
		transactionSynchronizationRegistry.registerInterposedSynchronization(new Synchronization() {
			@Override
			public void beforeCompletion() {
			}

			@Override
			public void afterCompletion(int status) {
				if (status != Status.STATUS_COMMITTED)
					// the writes were rolled back, so nothing they implied happened, and
					// the values read alongside them may never have existed
					return;

				// invalidations first, so a row republished by a write survives that
				// write's own invalidation of the searches that would have found it
				registered.invalidations.forEach(cache::invalidate);
				registered.injections.forEach(Runnable::run);
			}
		});

		return registered;
	}

	/**
	 * Raises an invalidation, at commit when a transaction is active.
	 *
	 * <p>
	 * Raised at once in any other status: outside a transaction there is nothing
	 * to wait for, and a transaction that is not active can no longer be counted
	 * on to deliver its commit, while discarding an entry early costs no more than
	 * a read.
	 * </p>
	 *
	 * @param hint invalidation to raise
	 */
	private void invalidate(IuRefreshableCacheHint<DaoKey, List<?>> hint) {
		if (!caching())
			// nothing holds a value to discard, and buffering the hint would register a
			// synchronization on the caller's transaction to do nothing at commit
			return;

		if (status() == Status.STATUS_ACTIVE)
			pending().invalidations.add(hint);
		else
			cache.invalidate(hint);
	}

	/**
	 * Publishes a value, at commit when a transaction is active.
	 *
	 * <p>
	 * Dropped in a transaction that is not active: one marked rollback-only will
	 * never commit what it read alongside its writes, and one already completing
	 * can no longer buffer work for its commit.
	 * </p>
	 *
	 * @param key   cache key
	 * @param value value read
	 * @param mark  sequence position taken before the read
	 */
	private void publish(DaoKey key, List<?> value, long mark) {
		final var status = status();
		if (status == Status.STATUS_NO_TRANSACTION)
			cache.publish(key, value, mark);
		else if (status == Status.STATUS_ACTIVE)
			pending().injections.add(() -> cache.publish(key, value, mark));
	}

	/**
	 * Publishes a read, along with the rows it carries, at commit when a
	 * transaction is active.
	 *
	 * @param key  cache key of the read
	 * @param rows rows read
	 * @param mark sequence position taken before the read
	 */
	private void publishRead(DaoKey key, List<?> rows, long mark) {
		// copied on the way in, and now rather than at commit: these rows have
		// already been handed to the caller, who may modify them before the
		// transaction ends and would otherwise be modifying what is published
		final var published = DaoCopy.copyOf(key.type(), rows);

		publish(key, published, mark);
		if (!key.isLoad())
			embedded(key.type(), published).forEach((embeddedKey, value) -> publish(embeddedKey, value, mark));
	}

	/**
	 * Resolves the entity type to key an entity's cache entries by.
	 *
	 * <p>
	 * A proxy resolves to the first interface it implements, matching how the
	 * delegate materializes an interface-mapped row; anything else describes
	 * itself.
	 * </p>
	 *
	 * @param bean entity instance
	 * @return entity type
	 */
	private static Class<?> entityType(Object bean) {
		final var type = bean.getClass();
		return Proxy.isProxyClass(type) //
				? type.getInterfaces()[0]
				: type;
	}

	/**
	 * Builds the invalidation a change to an entity type implies when the rows it
	 * affected cannot be named.
	 *
	 * <p>
	 * Everything cached for that type is discarded, loads included. This is the
	 * honest answer when something changed and the layer cannot say what: a load
	 * left in place would go on serving a row the caller has already replaced.
	 * </p>
	 *
	 * @param type entity type changed
	 * @return invalidation
	 */
	private static IuRefreshableCacheHint<DaoKey, List<?>> clearType(Class<?> type) {
		return new IuRefreshableCacheHint<DaoKey, List<?>>() {
			@Override
			public boolean shouldClear(DaoKey candidate) {
				return candidate.type().equals(type);
			}
		};
	}

	/**
	 * Builds the invalidation a write to one named row implies.
	 *
	 * <p>
	 * Every search of that type is discarded: a write can add a row to a result, or
	 * remove one from it, and the cache has no way to tell which searches the row
	 * would have matched. That includes a load whose parameters were not the
	 * canonical primary key, which is cached as a query for exactly this reason.
	 * Canonical loads of other rows are left alone, since a write to one row says
	 * nothing about any other.
	 * </p>
	 *
	 * @param type    entity type written
	 * @param loadKey key of the row written, discarded along with the searches;
	 *                null when the row is being republished, so that the value the
	 *                write itself produced survives its own invalidation
	 * @return invalidation
	 */
	private static IuRefreshableCacheHint<DaoKey, List<?>> writeHint(Class<?> type, DaoKey loadKey) {
		return new IuRefreshableCacheHint<DaoKey, List<?>>() {
			@Override
			public boolean shouldClear(DaoKey candidate) {
				if (!candidate.type().equals(type))
					return false;

				return !candidate.isLoad() //
						|| candidate.equals(loadKey);
			}
		};
	}

	/**
	 * Applies a write's invalidation, and republishes the row it wrote.
	 *
	 * @param bean      entity written
	 * @param republish whether the entity's own state is the state now stored, and
	 *                  so is worth republishing; false for a delete
	 */
	private void wrote(Object bean, boolean republish) {
		if (!caching())
			// checked before the key is read rather than relying on the guard in
			// invalidate: reading a mapped key calls into IuSqlBuilder, which is the
			// caller's to implement and need not be cheap
			return;

		final var type = entityType(bean);
		final var parameters = primaryKeyParameters(bean, type);
		if (parameters == null) {
			// the row cannot be named, so it cannot be republished and its load cannot
			// be singled out; every load of the type is suspect
			invalidate(clearType(type));
			return;
		}

		final var loadKey = DaoKey.load(type, parameters);

		// a transaction that is not active drops what it would publish, so its write
		// discards the row's load rather than sparing it for a republication that
		// will never come
		final var status = status();
		final var republishing = republish //
				&& (status == Status.STATUS_NO_TRANSACTION //
						|| status == Status.STATUS_ACTIVE);

		// a republished row is not invalidated by the write that produced it, so the
		// hint spares its key and the mark is taken after the hint is raised
		invalidate(writeHint(type, republishing ? null : loadKey));

		if (!republishing)
			return;

		// copied now, not at commit: the caller still holds this bean and may go on
		// modifying it after the write that published it
		final var value = Collections.singletonList(DaoCopy.copyOf(bean));
		if (status == Status.STATUS_ACTIVE)
			// the invalidation above is only buffered, so a mark taken now would
			// predate it, and every read a concurrent reader makes before the commit;
			// such a read can cache the row as it stood before this write, and would
			// then outrank the republication. Marked at commit instead, after the
			// buffered invalidations are raised, as it would be outside a transaction.
			pending().injections.add(() -> cache.publish(loadKey, value, cache.mark()));
		else
			cache.publish(loadKey, value, cache.mark());
	}

	/**
	 * Discards what a failed write was about, at once.
	 *
	 * <p>
	 * Not buffered for a commit, even inside an active transaction: a write that
	 * failed changed nothing to wait for, and the entry that led the caller to
	 * attempt it, typically a row that has since been deleted, is the one that
	 * should not be served again, whatever becomes of the transaction.
	 * </p>
	 *
	 * @param bean entity the write was attempted with
	 */
	private void failed(Object bean) {
		if (!caching())
			return;

		final var type = entityType(bean);
		final var parameters = primaryKeyParameters(bean, type);
		cache.invalidate(parameters == null //
				? clearType(type)
				: writeHint(type, DaoKey.load(type, parameters)));
	}

	/**
	 * Runs a write through the delegate, then applies what it implies for the
	 * cache.
	 *
	 * @param write     delegated write
	 * @param bean      entity written
	 * @param republish whether a successful write leaves the entity's own state as
	 *                  the state now stored
	 */
	private void write(Runnable write, Object bean, boolean republish) {
		try {
			write.run();
		} catch (RuntimeException e) {
			failed(bean);
			throw e;
		}
		wrote(bean, republish);
	}

	/**
	 * Takes the single row a load answers with.
	 *
	 * @param rows rows the load resolved to
	 * @return the row
	 * @throws EntityNotFoundException  if the load found no row
	 * @throws NonUniqueResultException if it found more than one
	 */
	private static Object single(List<?> rows) {
		if (rows.isEmpty())
			throw new EntityNotFoundException("No row found");
		if (rows.size() > 1)
			throw new NonUniqueResultException("Expected one row, found " + rows.size());
		return rows.get(0);
	}

	@Override
	public <B> B loadBean(Class<B> beanClass, Map<String, ?> idParams) {
		return loadBean(beanClass, idParams, false);
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>
	 * The read is keyed as described under <em>How a load is keyed</em> above, and
	 * delegated with the canonical parameters when there are any, so the value
	 * cached is what a read with that key produces.
	 * </p>
	 */
	@Override
	public <B> B loadBean(Class<B> beanClass, Map<String, ?> idParams, boolean observe) {
		if (!caching())
			return delegate.loadBean(beanClass, idParams, observe);

		Objects.requireNonNull(idParams, "idParams");
		final var canonical = loadKey.apply(beanClass, idParams);
		final DaoKey key;
		final Map<String, ?> parameters;
		if (canonical == null) {
			key = DaoKey.query(beanClass, idParams);
			parameters = idParams;
		} else {
			key = DaoKey.load(beanClass, canonical);
			parameters = canonical;
		}

		if (!observe && !transactional())
			// copied on the way out: the cache answers every reader with the one
			// instance it holds, and the caller is free to modify what it is given
			return beanClass.cast(DaoCopy.copyOf(single(IuException.unchecked(() -> cache.apply(key)))));

		final var mark = cache.mark();
		final B bean;
		try {
			bean = delegate.loadBean(beanClass, parameters, observe);
		} catch (EntityNotFoundException e) {
			publishRead(key, Collections.emptyList(), mark);
			throw e;
		}
		publishRead(key, Collections.singletonList(bean), mark);
		return bean;
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>
	 * An observed search is delegated, as a transactional one is, and contributes
	 * what it read to the cache the same way.
	 * </p>
	 */
	@Override
	public <B> List<B> searchBeans(Class<B> beanClass, Map<String, ?> idParams, boolean observe, int maxResults) {
		if (!caching())
			// the delegate rejects a negative cap on the same terms, so leave that to it
			return delegate.searchBeans(beanClass, idParams, observe, maxResults);

		if (maxResults < 0)
			throw new IllegalArgumentException("maxResults must not be negative");

		final var key = DaoKey.search(beanClass, Objects.requireNonNull(idParams, "idParams"), maxResults);
		if (!observe && !transactional())
			return castResults(DaoCopy.copyOf(beanClass, IuException.unchecked(() -> cache.apply(key))));

		final var mark = cache.mark();
		final var results = delegate.searchBeans(beanClass, idParams, observe, maxResults);
		publishRead(key, results, mark);
		return results;
	}

	/**
	 * Re-types a cached result list.
	 *
	 * <p>
	 * Safe because {@link DaoKey#type()} participates in cache-key equality, so a
	 * hit can only have been stored by a read of the same entity type.
	 * </p>
	 *
	 * @param results cached results
	 * @param <B>     entity type
	 * @return the same list, re-typed
	 */
	@SuppressWarnings("unchecked")
	private static <B> List<B> castResults(List<?> results) {
		return (List<B>) results;
	}

	@Override
	public void updateBean(Object bean) {
		write(() -> delegate.updateBean(bean), bean, true);
	}

	@Override
	public void saveBean(Object bean) {
		write(() -> delegate.saveBean(bean), bean, true);
	}

	@Override
	public void deleteBean(Object bean) {
		write(() -> delegate.deleteBean(bean), bean, false);
	}

	/**
	 * Discards everything this cache holds, after a write too broad to describe.
	 *
	 * <p>
	 * Only this cache: the delegate has already evicted what it changed by the time
	 * a bulk write returns, so routing through {@link #clear()} would clear it a
	 * second time and leave this layer doing work of its own on a DAO configured
	 * with no refresh TTL.
	 * </p>
	 */
	private void invalidateEverything() {
		invalidate(IuRefreshableCacheHint.clearAll());
	}

	/**
	 * Runs a bulk write through the delegate, then discards everything this cache
	 * holds.
	 *
	 * <p>
	 * A bulk write that fails may already have written some of its rows, and
	 * {@link IuDao} leaves those written, so a failure discards everything at once,
	 * on the same terms as {@link #failed(Object)}: not buffered for a commit,
	 * whatever the transaction status.
	 * </p>
	 *
	 * @param write delegated bulk write
	 */
	private void bulkWrite(Runnable write) {
		try {
			write.run();
		} catch (RuntimeException e) {
			// a no-op when the configuration in effect disables caching
			cache.invalidate(IuRefreshableCacheHint.clearAll());
			throw e;
		}
		invalidateEverything();
	}

	@Override
	public void insertBeans(Iterable<?> beans) {
		bulkWrite(() -> delegate.insertBeans(beans));
	}

	@Override
	public void updateBeans(Iterable<?> beans) {
		bulkWrite(() -> delegate.updateBeans(beans));
	}

	@Override
	public void saveBeans(Iterable<?> beans) {
		bulkWrite(() -> delegate.saveBeans(beans));
	}

	@Override
	public void clear() {
		delegate.clear();

		// a caller clearing by hand has changed something this layer cannot describe
		invalidateEverything();
	}

	@Override
	public void clear(Class<?> beanClass) {
		delegate.clear(beanClass);
		invalidate(clearType(Objects.requireNonNull(beanClass, "beanClass")));
	}

	/**
	 * Wraps a query with the cache's result list.
	 *
	 * <p>
	 * The operation is created lazily so a cache miss resolves exactly one query,
	 * on the cache's pooled thread, rather than opening one query for the wrapper
	 * and another for its cached rows. Asking for JDBC state, including a result
	 * set, creates a separate delegate operation and bypasses the list cache; a
	 * transaction also receives the delegate operation directly so its reads stay
	 * within its own transactional view.
	 * </p>
	 *
	 * <p>
	 * The key determines whether resolved rows are also published as entity loads:
	 * generated bean queries can do so because their mappings select complete
	 * entities, whereas raw SQL queries cache only their complete result list.
	 * </p>
	 *
	 * @param beanClass row type the query materializes
	 * @param query     creates the delegate operation if one is required
	 * @param key       cache key for the query's complete result list
	 * @param <B>       entity type
	 * @return cached query, or a delegate query when caching is inactive or the
	 *         caller is transactional
	 */
	private <B> SqlQuery<B> cachedQuery(Class<B> beanClass, Supplier<SqlQuery<B>> query, DaoKey key) {
		if (!caching() || transactional())
			return query.get();

		return new CachedSqlQuery<>(query,
				() -> castResults(DaoCopy.copyOf(beanClass, IuException.unchecked(key, cache))));
	}

	/**
	 * Wraps a statement generated from one entity, so that running it invalidates
	 * what it changed.
	 *
	 * <p>
	 * The row is invalidated rather than republished. A generated statement is a
	 * template the caller drives: it may be run more than once, it may not be run
	 * at all, and in the {@link #getBeanUpdate(Object, Supplier)} form it carries
	 * only the columns that differ from a prior state. None of that makes the
	 * bean's own fields a trustworthy account of the row afterwards, which is what
	 * republishing would assert.
	 * </p>
	 *
	 * @param statement statement to wrap
	 * @param bean      entity the statement was generated from
	 * @return wrapped statement, or {@code statement} when the cache is inert
	 */
	private SqlStatement cachedStatement(SqlStatement statement, Object bean) {
		if (!caching())
			return statement;

		return new CachedSqlStatement(statement, () -> wrote(bean, false));
	}

	@Override
	public TableDefinition getTableDefinition(String tableName) {
		return delegate.getTableDefinition(tableName);
	}

	@Override
	public Iterable<String> getPrimaryKeyProperties(Class<?> beanClass) {
		return delegate.getPrimaryKeyProperties(beanClass);
	}

	@Override
	public Map<String, Object> getBeanKey(Object bean) {
		return delegate.getBeanKey(bean);
	}

	@Override
	public <B> B newBean(Class<B> beanClass, Map<String, ?> idParams) {
		return delegate.newBean(beanClass, idParams);
	}

	@Override
	public SqlStatement getStatement(String sql, Iterable<?> args) {
		// caller SQL naming neither an entity type nor a row: there is nothing to
		// invalidate by, and clearing the whole cache on every raw statement would
		// make the layer's cost unpredictable. This is the one write path that
		// leaves the cache stale, and the one place IuDao's standing instruction to
		// call clear() after modifying rows by other means still applies.
		return delegate.getStatement(sql, args);
	}

	@Override
	public boolean exists(String sql, Iterable<?> args) {
		return cachedExists(() -> delegate.exists(sql, args), DaoKey.exists(sql, args));
	}

	@Override
	public boolean exists(Class<?> beanClass, Iterable<String> where, Iterable<?> args) {
		return cachedExists(() -> delegate.exists(beanClass, where, args), DaoKey.exists(beanClass, where, args));
	}

	@Override
	public boolean exists(Class<?> beanClass, Map<String, ?> idParams) {
		return cachedExists(() -> delegate.exists(beanClass, idParams), DaoKey.exists(beanClass, idParams));
	}

	/**
	 * Answers an existence probe from the cache, when one applies.
	 *
	 * <p>
	 * Only the answer is cached, as a single-element list, so a hit never copies or
	 * materializes rows. The probe is delegated directly when caching is inactive
	 * or the caller is transactional, as for any other read. A write to the entity
	 * type evicts its answers like everything else cached for that type; the answer
	 * to a raw SQL probe names no entity, so only {@link #clear()} or expiration
	 * evicts it.
	 * </p>
	 *
	 * @param probe delegates the probe
	 * @param key   cache key of the probe
	 * @return true if the probe selected at least one row
	 */
	private boolean cachedExists(Supplier<Boolean> probe, DaoKey key) {
		if (!caching() || transactional())
			return probe.get();

		return (Boolean) IuException.unchecked(key, cache).get(0);
	}

	@Override
	public <B> SqlQuery<B> getBeanQuery(Class<B> beanClass, Iterable<String> where, Iterable<?> args) {
		return cachedQuery(beanClass, () -> delegate.getBeanQuery(beanClass, where, args),
				DaoKey.query(beanClass, where, args));
	}

	@Override
	public <B> SqlQuery<B> getBeanQuery(Class<B> beanClass, Iterable<String> where, Iterable<String> order,
			Iterable<?> args) {
		return cachedQuery(beanClass, () -> delegate.getBeanQuery(beanClass, where, order, args),
				DaoKey.query(beanClass, where, order, args));
	}

	@Override
	public <B> SqlQuery<B> getBeanQuery(Class<B> beanClass, Map<String, ?> idParams) {
		return cachedQuery(beanClass, () -> delegate.getBeanQuery(beanClass, idParams),
				DaoKey.query(beanClass, idParams));
	}

	@Override
	public SqlStatement getBeanUpdate(Object bean) {
		return cachedStatement(delegate.getBeanUpdate(bean), bean);
	}

	@Override
	public SqlStatement getBeanUpdate(Object bean, Supplier<?> passive) {
		return cachedStatement(delegate.getBeanUpdate(bean, passive), bean);
	}

	@Override
	public SqlStatement getBeanInsert(Object bean) {
		return cachedStatement(delegate.getBeanInsert(bean), bean);
	}

	@Override
	public SqlStatement getBeanDelete(Object bean) {
		return cachedStatement(delegate.getBeanDelete(bean), bean);
	}

	@Override
	public <B> SqlQuery<B> getQuery(Class<B> beanClass, String sql, Iterable<?> args) {
		return cachedQuery(beanClass, () -> delegate.getQuery(beanClass, sql, args), DaoKey.sql(beanClass, sql, args));
	}

	@Override
	public <B> SqlQuery<B> getFactoryQuery(Function<ResultSet, B> factory, String sql, Iterable<?> args) {
		return delegate.getFactoryQuery(factory, sql, args);
	}

}
