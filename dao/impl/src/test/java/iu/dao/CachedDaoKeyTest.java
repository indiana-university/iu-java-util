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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import edu.iu.IuException;
import edu.iu.IuRefreshableCacheConfiguration;
import edu.iu.dao.IuDao;
import edu.iu.dao.IuEntityDao;
import edu.iu.dao.SqlQuery;
import edu.iu.test.IuTestLogger;
import jakarta.persistence.Column;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.TransactionSynchronizationRegistry;

/**
 * Covers how the process-wide cache keys a load, with the real
 * {@link IuSqlBuilderImpl} and a delegate that matches rows the way the
 * database does: a load naming a row in any spelling the database accepts must
 * be invalidated by a write to that row.
 */
@SuppressWarnings("javadoc")
public class CachedDaoKeyTest {

	/** Keyed by a URI held in a character column. */
	@Table(name = "LINKS")
	public static class Link {
		@Id
		@Column(name = "LINK")
		private URI link;

		@Column(name = "LABEL")
		private String label;

		Link() {
		}

		Link(URI link, String label) {
			this.link = link;
			this.label = label;
		}
	}

	/** Keyed by a long. */
	@Table(name = "NUMBERED")
	public static class Numbered {
		@Id
		@Column(name = "ID")
		private long id;

		@Column(name = "LABEL")
		private String label;

		Numbered() {
		}

		Numbered(long id, String label) {
			this.id = id;
			this.label = label;
		}
	}

	/** Keyed CRUD over {@link Link}, through the cached DAO. */
	private class LinkDao extends IuEntityDao<URI, Object, Link> {
		@Override
		protected IuDao dao() {
			return dao;
		}
	}

	private static final URI A = URI.create("https://example.edu/a");

	private final List<Object> rows = new ArrayList<>();
	private final AtomicInteger loads = new AtomicInteger();
	private final Map<Object, Object> resources = new HashMap<>();
	private final List<Synchronization> synchronizations = new ArrayList<>();
	private int status;
	private CachedDao dao;

	/**
	 * Determines whether a stored row matches load parameters, comparing bound
	 * values as the database would.
	 */
	private static boolean matches(Object row, Map<String, ?> params) {
		final var meta = EntityMetaData.of(row.getClass());
		for (final var entry : params.entrySet()) {
			final var column = meta.resolveColumn(entry.getKey());
			if (!IuSqlBuilderImpl.sameBinding(column.normalizeArgument(DaoUtils.getPropertyValue(row, column)),
					column.normalizeArgument(entry.getValue())))
				return false;
		}
		return true;
	}

	private List<Object> find(Class<?> type, Map<String, ?> params) {
		final List<Object> found = new ArrayList<>();
		for (final var row : rows)
			if (type.isInstance(row) && matches(row, params))
				found.add(DaoCopy.copyOf(row));
		return found;
	}

	private static Map<String, Object> key(Object row) {
		final var meta = EntityMetaData.of(row.getClass());
		final Map<String, Object> key = new HashMap<>();
		for (final var column : meta.idColumns)
			key.put(column.propertyName, DaoUtils.getPropertyValue(row, column));
		return key;
	}

	private boolean remove(Object bean) {
		final var key = key(bean);
		return rows.removeIf(row -> row.getClass() == bean.getClass() && key(row).equals(key));
	}

	@BeforeEach
	public void setup() {
		IuTestLogger.allow("edu.iu.IuRefreshableCache", Level.FINE);
		IuTestLogger.allow("iu.dao.CachedDao", Level.FINE);

		status = Status.STATUS_NO_TRANSACTION;
		final var transactionManager = mock(TransactionManager.class);
		IuException.unchecked(() -> {
			when(transactionManager.getStatus()).thenAnswer(a -> status);
		});

		final var registry = mock(TransactionSynchronizationRegistry.class);
		when(registry.getResource(any())).thenAnswer(a -> resources.get(a.getArgument(0)));
		doAnswer(a -> resources.put(a.getArgument(0), a.getArgument(1))).when(registry).putResource(any(), any());
		doAnswer(a -> synchronizations.add(a.getArgument(0))).when(registry).registerInterposedSynchronization(any());

		final var delegate = mock(IuDao.class, Mockito.CALLS_REAL_METHODS);
		doAnswer(a -> {
			loads.incrementAndGet();
			final var found = find(a.getArgument(0), a.getArgument(1));
			if (found.isEmpty())
				throw new EntityNotFoundException();
			return found.get(0);
		}).when(delegate).loadBean(any(), anyMap());
		doAnswer(a -> {
			final var query = mock(SqlQuery.class);
			when(query.getResults()).thenReturn(find(a.getArgument(0), a.getArgument(1)));
			return query;
		}).when(delegate).getBeanQuery(any(), anyMap());
		doAnswer(a -> {
			final Object bean = a.getArgument(0);
			remove(bean);
			rows.add(DaoCopy.copyOf(bean));
			return null;
		}).when(delegate).saveBean(any());
		doAnswer(a -> {
			if (!remove(a.getArgument(0)))
				throw new EntityNotFoundException();
			return null;
		}).when(delegate).deleteBean(any());

		final var sqlBuilder = new IuSqlBuilderImpl();
		when(delegate.getPrimaryKeyProperties(any()))
				.thenAnswer(a -> sqlBuilder.getPrimaryKeyProperties(a.getArgument(0)));

		final IuRefreshableCacheConfiguration config = new IuRefreshableCacheConfiguration() {
			@Override
			public Duration getRefreshTtl() {
				return Duration.ofMinutes(5L);
			}
		};
		dao = new CachedDao(delegate, sqlBuilder, sqlBuilder::canonicalKey, transactionManager, registry,
				() -> config);
	}

	private void commit() {
		final var completing = List.copyOf(synchronizations);
		synchronizations.clear();
		completing.forEach(Synchronization::beforeCompletion);
		status = Status.STATUS_NO_TRANSACTION;
		resources.clear();
		completing.forEach(s -> s.afterCompletion(Status.STATUS_COMMITTED));
	}

	@Test
	public void testALoadByAUriInAnySpellingIsInvalidatedByADelete() {
		rows.add(new Link(A, "one"));

		final var byUri = dao.loadBean(Link.class, Map.of("link", A));
		dao.loadBean(Link.class, Map.of("LINK", A.toString()));
		assertEquals(1, loads.get(), "two spellings of one key were cached apart");

		dao.deleteBean(byUri);

		assertThrows(EntityNotFoundException.class, () -> dao.loadBean(Link.class, Map.of("link", A)));
		assertThrows(EntityNotFoundException.class, () -> dao.loadBean(Link.class, Map.of("link", A.toString())));
	}

	@Test
	public void testALoadByAnIntegerForALongKeyIsInvalidatedByASave() {
		rows.add(new Numbered(5L, "one"));

		assertEquals("one", dao.loadBean(Numbered.class, Map.of("id", 5)).label);
		dao.saveBean(new Numbered(5L, "two"));

		assertEquals("two", dao.loadBean(Numbered.class, Map.of("id", 5)).label);
		assertEquals("two", dao.loadBean(Numbered.class, Map.of("ID", 5L)).label);
		assertEquals(1, loads.get(), "the saved row was not republished under the key it was loaded by");
	}

	@Test
	public void testALoadByAColumnNameIsInvalidatedByADelete() {
		final var row = new Numbered(5L, "one");
		rows.add(row);

		dao.loadBean(Numbered.class, Map.of("ID", 5L));
		dao.deleteBean(row);
		assertThrows(EntityNotFoundException.class, () -> dao.loadBean(Numbered.class, Map.of("ID", 5L)));
	}

	@Test
	public void testALoadNamingMoreThanTheKeyIsInvalidatedByAnyWriteOfItsType() {
		rows.add(new Numbered(5L, "one"));
		final Map<String, Object> byKeyAndLabel = Map.of("id", 5, "label", "one");

		assertEquals("one", dao.loadBean(Numbered.class, byKeyAndLabel).label);
		dao.saveBean(new Numbered(5L, "two"));
		assertThrows(EntityNotFoundException.class, () -> dao.loadBean(Numbered.class, byKeyAndLabel));
	}

	@Test
	public void testATransactionalDeleteDoesNotResurrectTheRowItRead() {
		rows.add(new Link(A, "one"));
		final var links = new LinkDao();

		// cached before the transaction
		assertEquals("one", links.load(A).label);

		status = Status.STATUS_ACTIVE;
		links.delete(A);
		commit();

		// the read the delete was based on is published at commit; under a key other
		// than the one the delete invalidated it would bring the row back
		assertThrows(EntityNotFoundException.class, () -> links.load(A));
		assertThrows(EntityNotFoundException.class, () -> dao.loadBean(Link.class, Map.of("link", A.toString())));
	}

	@Test
	public void testADeleteOfARowDeletedElsewhereIsQuietAndForgetsIt() {
		rows.add(new Link(A, "one"));
		final var links = new LinkDao();
		assertEquals("one", links.load(A).label);

		// deleted by another process: the cached row is stale
		rows.clear();
		links.delete(A);
		links.delete(A);
		assertThrows(EntityNotFoundException.class, () -> links.load(A));
	}
}
