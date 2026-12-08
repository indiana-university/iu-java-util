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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.beans.Introspector;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import edu.iu.IuRefreshableCacheConfiguration;
import edu.iu.dao.IuDao;
import edu.iu.dao.IuSqlBuilder;
import edu.iu.test.IuTestLogger;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.Id;
import jakarta.persistence.NonUniqueResultException;
import jakarta.persistence.Table;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.TransactionSynchronizationRegistry;

/** Unit tests for the JDBC DAO using JDBC interface doubles. */
@SuppressWarnings("javadoc")
public class JdbcDaoTest {

	private enum Choice {
		YES
	}

	public static class Values {
		private String string;
		private byte[] bytes;
		private Reader reader;
		private Date date;
		private Time time;
		private Timestamp timestamp;
		private Choice choice;
		private byte byteValue;
		private short shortValue;
		private int intValue;
		private long longValue;
		private float floatValue;
		private double doubleValue;
		private boolean booleanValue;
		private char charValue;

		public void setString(String value) {
			string = value;
		}

		public void setBytes(byte[] value) {
			bytes = value;
		}

		public void setReader(Reader value) {
			reader = value;
		}

		public void setDate(Date value) {
			date = value;
		}

		public void setTime(Time value) {
			time = value;
		}

		public void setTimestamp(Timestamp value) {
			timestamp = value;
		}

		public void setChoice(Choice value) {
			choice = value;
		}

		public void setByteValue(byte value) {
			byteValue = value;
		}

		public void setShortValue(short value) {
			shortValue = value;
		}

		public void setIntValue(int value) {
			intValue = value;
		}

		public void setLongValue(long value) {
			longValue = value;
		}

		public void setFloatValue(float value) {
			floatValue = value;
		}

		public void setDoubleValue(double value) {
			doubleValue = value;
		}

		public void setBooleanValue(boolean value) {
			booleanValue = value;
		}

		public void setCharValue(char value) {
			charValue = value;
		}
	}

	private static final class PrivateBean {
		private PrivateBean() {
		}
	}

	/** Has no no-argument constructor, so it cannot back a query result. */
	public static class NoDefaultConstructor {
		public NoDefaultConstructor(String unused) {
		}
	}

	public static class ThrowingBean {
		public void setValue(String value) {
			throw new IllegalStateException(value);
		}
	}

	@Entity
	@Table(name = "bean", schema = "s")
	public static class Bean {
		private String firstName;
		private int age;

		@Id
		@Column(name = "FIRST_NAME")
		public String getFirstName() {
			return firstName;
		}

		public void setFirstName(String firstName) {
			this.firstName = firstName;
		}

		@Column(name = "AGE")
		public int getAge() {
			return age;
		}

		public void setAge(int age) {
			this.age = age;
		}
	}

	/** An entity with no non-key columns to update. */
	@Entity
	@Table(name = "key_only", schema = "s")
	public static class KeyOnlyBean {
		private long id;

		@Id
		@Column(name = "ID")
		public long getId() {
			return id;
		}

		public void setId(long id) {
			this.id = id;
		}
	}

	@Test
	public void testFactoryStatementQueryMetadataAndCrud() {
		final var jdbc = new Jdbc();
		final var registry = registry();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry,
				builder());

		assertEquals(1, dao.getStatement("update t set a=?", List.of("a")).execute());
		assertEquals("a", jdbc.bound.get(1));
		assertEquals("factory", dao.getFactoryQuery(rs -> "factory", "select 1").getSingleResult());
		assertEquals(2, dao.getQuery(Bean.class, "select first_name, age").getResults().size());
		final var page = dao.getQuery(Bean.class, "select first_name, age");
		assertEquals(1, page.getResults(1).size());
		assertEquals(1, page.getResults(1).size());
		page.close();
		assertEquals("Ada", dao.getQuery(Bean.class, "select first_name, age").getFirstRecord().getFirstName());
		assertThrows(EntityNotFoundException.class, () -> dao.getQuery(Bean.class, "empty").getSingleResult());
		assertThrows(NonUniqueResultException.class,
				() -> dao.getQuery(Bean.class, "select first_name, age").getSingleResult());
		assertEquals(2, dao.getQuery(Bean.class, "select first_name, age").getResultStream().count());

		final var table = dao.getTableDefinition("thing");
		assertEquals(null, table.getTableCat());
		assertEquals(null, table.getTableSchem());
		assertEquals("THING", table.getTableName());
		assertEquals("TABLE", table.getTableType());
		final var column = table.getColumns().iterator().next();
		assertEquals("ID", column.getColumnName());
		assertEquals(4, column.getDataType());
		assertEquals("INTEGER", column.getTypeName());
		assertEquals(8, column.getColumnSize());
		assertEquals(0, column.getDecimalDigits());
		assertEquals(10, column.getNumPrecRadix());
		assertThrows(EntityNotFoundException.class, () -> dao.getTableDefinition("missing"));

		final var bean = new Bean();
		bean.setFirstName("Grace");
		dao.updateBean(bean);
		dao.saveBean(bean);
		dao.deleteBean(bean);
		dao.insertBeans(List.of(bean));
		dao.updateBeans(List.of(bean));
		dao.saveBeans(List.of(bean));
		assertTrue(jdbc.closed.get() > 0);
	}

	@Test
	public void testSaveBean_keyOnlyEntityLoadsExistingRowWithoutIssuingUpdate() {
		final var jdbc = new Jdbc();
		final var statements = new ArrayList<String>();
		final var bean = new KeyOnlyBean();
		bean.setId(1L);

		new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of(Map.of("ID", 1L))), statements),
				transactionManager(Status.STATUS_NO_TRANSACTION), registry(), new IuSqlBuilderImpl()).saveBean(bean);

		assertEquals(1, statements.size());
		assertTrue(statements.get(0).startsWith("SELECT"));
	}

	@Test
	public void testSaveBean_keyOnlyEntityInsertsWhenNoRowExists() {
		final var jdbc = new Jdbc();
		final var statements = new ArrayList<String>();
		final var bean = new KeyOnlyBean();
		bean.setId(1L);

		new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of()), statements), transactionManager(Status.STATUS_NO_TRANSACTION),
				registry(), new IuSqlBuilderImpl()).saveBean(bean);

		assertEquals(2, statements.size());
		assertTrue(statements.get(0).startsWith("SELECT"));
		assertTrue(statements.get(1).startsWith("INSERT"));
	}

	@Test
	public void testSaveBean_mappedEntityWithNoChangedPropertiesDoesNotLoadOrInsert() {
		final var jdbc = new Jdbc();

		assertDoesNotThrow(() -> new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION),
				registry(), unchangedBuilder()).saveBean(new Person()));

		assertEquals(0, jdbc.prepared.get(), "an entity with a non-key @Column must not be treated as key-only");
	}

	@Test
	public void testSearchCacheLoadAndValidation() {
		final var jdbc = new Jdbc();
		final var resources = new HashMap<Object, Object>();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_ACTIVE), registry(resources),
				builder());
		final var params = Map.of("id", 1);
		assertEquals(1, dao.searchBeans(Bean.class, params, false, 1).size());
		final var prepared = jdbc.prepared.get();
		assertEquals(1, dao.searchBeans(Bean.class, params, true, 1).size());
		assertEquals(prepared, jdbc.prepared.get());
		assertEquals("Ada", dao.loadBean(Bean.class, params).getFirstName());
		assertEquals("Ada", dao.loadBean(Bean.class, params).getFirstName());
		assertEquals(1, dao.searchBeans(Bean.class, params, false, 0).size());
		dao.clear(Values.class);
		dao.clear(Bean.class);
		dao.clear();
		assertThrows(IllegalArgumentException.class, () -> dao.searchBeans(Bean.class, params, false, -1));
		assertThrows(IllegalArgumentException.class, () -> dao.getQuery(Bean.class, "select").getResults(0));
		// A class with no no-argument constructor cannot back a query result.
		assertThrows(IllegalArgumentException.class,
				() -> dao.getQuery(NoDefaultConstructor.class, "select first_name, age").getResults());
	}

	@Test
	public void testARollbackOnlyTransactionKeepsItsOwnCache() {
		final var jdbc = new Jdbc();
		final var resources = new HashMap<Object, Object>();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_MARKED_ROLLBACK),
				registry(resources), builder());
		final var params = Map.of("id", 1);
		assertEquals("Ada", dao.loadBean(Bean.class, params).getFirstName());
		final var prepared = jdbc.prepared.get();
		assertEquals("Ada", dao.loadBean(Bean.class, params).getFirstName());
		assertEquals(prepared, jdbc.prepared.get(), "a rollback-only transaction read through its own cache");
		assertFalse(resources.isEmpty());
	}

	@Test
	public void testACompletingTransactionReadsThrough() {
		final var jdbc = new Jdbc();
		final var resources = new HashMap<Object, Object>();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_COMMITTING),
				registry(resources), builder());
		final var params = Map.of("id", 1);
		dao.loadBean(Bean.class, params);
		final var prepared = jdbc.prepared.get();
		dao.loadBean(Bean.class, params);
		assertEquals(prepared + 1, jdbc.prepared.get());
		assertTrue(resources.isEmpty(), "a completing transaction was given a cache");
	}

	/** Interface entity exposing a mutable value. */
	@Entity
	@Table(name = "blob", schema = "s")
	public interface BlobView {
		@Id
		@Column(name = "ID")
		String getId();

		@Column(name = "DATA")
		Object getData();
	}

	@Test
	public void testAnInterfaceEntityAnswersAMutableValueWithACopy() {
		final var data = new byte[] { 1, 2 };
		final var row = new LinkedHashMap<String, Object>();
		row.put("ID", "a");
		row.put("DATA", data);

		final var view = daoOver(row).getBeanQuery(BlobView.class, List.of()).getSingleResult();
		final var first = (byte[]) view.getData();
		assertNotSame(data, first);
		first[0] = 9;
		assertEquals(1, ((byte[]) view.getData())[0], "a reader modified the view's snapshot");
	}

	@Test
	public void testSpiFactory() {
		final var jdbc = new Jdbc();
		final IuDao dao = IuDao.of(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry());
		assertInstanceOf(JdbcDao.class, dao);
		assertThrows(NullPointerException.class, () -> IuDao.of(null, transactionManager(0), registry()));
	}

	@Test
	public void testSpiFactoryWithACacheConfiguration() {
		IuTestLogger.allow("edu.iu.IuRefreshableCache", Level.FINE);
		IuTestLogger.allow("iu.dao.CachedDao", Level.FINE);

		final var jdbc = new Jdbc();
		final IuRefreshableCacheConfiguration config = new IuRefreshableCacheConfiguration() {
			@Override
			public Duration getRefreshTtl() {
				return Duration.ofMinutes(5L);
			}
		};

		// the cache layer wraps the DAO rather than replacing it, so the delegate is
		// still a JdbcDao and still answers everything the cache does not
		final var cached = IuDao.of(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry(),
				() -> config);
		assertInstanceOf(CachedDao.class, cached);
		assertEquals("Ada", cached.searchBeans(Bean.class, Map.of()).get(0).getFirstName());
	}

	@Test
	public void testExistsReportsWhetherTheQuerySelectsARow() {
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry(),
				builder());
		assertTrue(dao.exists("select first_name, age", List.of()));
		assertFalse(dao.exists("empty", List.of()));
		assertTrue(dao.exists(Bean.class, List.of(), List.of()));
		assertTrue(dao.exists(Bean.class, Map.of("id", 1)));
	}

	@Test
	public void testEveryQueryOverloadAndInfrastructureFailure() {
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry(),
				builder());
		assertEquals(1, dao.getBeanQuery(Bean.class, List.of()).getResults().size());
		assertEquals(1, dao.getBeanQuery(Bean.class, List.of(), List.of("first_name"), List.of()).getResults().size());
		final var bean = new Bean();
		assertEquals(1, dao.getBeanUpdate(bean, () -> bean).execute());
		assertEquals(1, dao.getBeanUpdate(bean, null).execute());
		assertEquals(1, dao.getStatement("update", null).execute());
		new JdbcDao(jdbc.dataSource(), transactionManager(0), registry());
		// A non-public no-argument constructor is still usable.
		assertInstanceOf(PrivateBean.class, dao.getQuery(PrivateBean.class, "select first_name, age").getFirstRecord());
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(failingDataSource(), transactionManager(0), registry(), builder())
						.getStatement("select").getPreparedStatement());
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(jdbc.dataSource(), throwingTransactionManager(), registry(), builder()).clear());
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(failingDataSource(), transactionManager(0), registry(), builder())
						.getTableDefinition("t"));
		assertThrows(NullPointerException.class, () -> dao.getBeanQuery(Bean.class, (Map<String, ?>) null));
		// A null entity must fail before the cache-eviction finally block, which would
		// otherwise replace the failure with its own NullPointerException.
		assertEquals("bean", assertThrows(NullPointerException.class, () -> dao.updateBean(null)).getMessage());
		assertEquals("bean", assertThrows(NullPointerException.class, () -> dao.deleteBean(null)).getMessage());
		assertEquals("SQL (1 args): update t set a=?", dao.getStatement("update t set a=?", List.of("a")).toString());
		assertEquals("Ada", new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_ACTIVE),
				registry(new HashMap<>()), builder()).loadBean(Bean.class, Map.of("id", 1)).getFirstName());
		assertEquals(1, dao.searchBeans(Bean.class, Map.of("id", 1), false, 1).size());
	}

	@Test
	public void testPrivateJdbcConversionAndCleanupBranches() throws Throwable {
		final var jdbc = new Jdbc();
		final var statement = jdbc.statement("select");
		invoke("prepare", new Class<?>[] { Connection.class, String.class, Iterable.class }, jdbc.connection(),
				"select", List.of(new char[] { 'a' }, new StringReader("b"), new byte[] { 1 }, 4));
		assertEquals(4, jdbc.bound.size());
		invoke("closeQuietly", new Class<?>[] { AutoCloseable.class }, (AutoCloseable) () -> {
			throw new Exception();
		});
		invoke("closeQuietly", new Class<?>[] { AutoCloseable.class }, new Object[] { null });

		final var rs = valueResultSet();
		assertEquals("s",
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, String.class));
		assertEquals(2, ((byte[]) invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs,
				1, byte[].class)).length);
		assertInstanceOf(Reader.class,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, Reader.class));
		assertInstanceOf(Date.class,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, Date.class));
		assertInstanceOf(Time.class,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, Time.class));
		assertInstanceOf(Timestamp.class, invoke("columnValue",
				new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, Timestamp.class));
		assertInstanceOf(Timestamp.class, invoke("columnValue",
				new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, java.util.Date.class));
		assertEquals(Choice.YES, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("YES"), 1, Choice.class));
		assertEquals((byte) 4,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, byte.class));
		assertEquals((short) 4,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, short.class));
		assertEquals(4,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, int.class));
		assertEquals(4L,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, long.class));
		assertEquals(4f,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, float.class));
		assertEquals(4d,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, double.class));
		assertEquals(4,
				invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1, Number.class));
		assertEquals(4, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class }, rs, 1,
				Integer.class));
		assertEquals(Boolean.TRUE, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("true"), 1, boolean.class));
		assertEquals(Boolean.TRUE, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				booleanValueResultSet(), 1, boolean.class));
		assertEquals(Boolean.TRUE, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("true"), 1, Boolean.class));
		assertEquals('x', invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("x"), 1, char.class));
		assertEquals(null, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet(""), 1, char.class));
		assertEquals('x', invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("x"), 1, Character.class));
		assertEquals("x", invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("x"), 1, Object.class));
		assertEquals("x", invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				stringValueResultSet("x"), 1, Bean.class));
		assertEquals(null, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				nullValueResultSet(), 1, String.class));
		assertEquals(null, invoke("columnValue", new Class<?>[] { ResultSet.class, int.class, Class.class },
				nullValueResultSet(), 1, int.class));
		assertThrows(EntityNotFoundException.class, () -> invoke("assertExactlyOne",
				new Class<?>[] { int.class, String.class, Object.class }, 0, "x", "b"));
		assertThrows(NonUniqueResultException.class, () -> invoke("assertExactlyOne",
				new Class<?>[] { int.class, String.class, Object.class }, 2, "x", "b"));
		// Row mapping failure surfaces as IllegalStateException, and a column matching
		// neither a mapped nor a lexically similar property is ignored.
		assertThrows(IllegalStateException.class, () -> new JdbcDao(dataSourceReturning(metadataFailingResultSet()),
				transactionManager(0), registry(), builder()).getQuery(Bean.class, "select").getResults());
		final var unmapped = new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of(Map.of("UNKNOWN", "x")))),
				transactionManager(0), registry(), builder()).getQuery(Bean.class, "select").getResults();
		assertEquals(1, unmapped.size());
		assertEquals(null, unmapped.get(0).getFirstName());

		// A null column leaves a primitive member at its default rather than failing.
		final var nullAge = new LinkedHashMap<String, Object>();
		nullAge.put("FIRST_NAME", "Ada");
		nullAge.put("AGE", null);
		final var withNull = new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of(nullAge))),
				transactionManager(0), registry(), builder()).getQuery(Bean.class, "select").getFirstRecord();
		assertEquals("Ada", withNull.getFirstName());
		assertEquals(0, withNull.getAge());

		// A setter that throws is reported against the member it was assigning.
		assertThrows(IllegalArgumentException.class,
				() -> new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of(Map.of("VALUE", "x")))),
						transactionManager(0), registry(), builder()).getQuery(ThrowingBean.class, "select")
						.getFirstRecord());

		jdbc.updateAbsent = true;
		new JdbcDao(jdbc.dataSource(), transactionManager(0), registry(), builder()).saveBean(new Bean());
		jdbc.updateAbsent = false;
		jdbc.updateCount = 2;
		assertThrows(NonUniqueResultException.class,
				() -> new JdbcDao(jdbc.dataSource(), transactionManager(0), registry(), builder())
						.updateBean(new Bean()));
		assertDoesNotThrow(() -> new JdbcDao(jdbc.dataSource(), transactionManager(0), registry(), unchangedBuilder())
				.updateBean(new Bean()));
	}

	/**
	 * Entity whose key column name bears no lexical resemblance to its property
	 * name, so it can only be populated through the {@code @Column} mapping.
	 */
	@Entity
	@Table(name = "person", schema = "s")
	public static class Person {
		private String employeeId;
		private String label;

		@Id
		@Column(name = "EMPLID")
		public String getEmployeeId() {
			return employeeId;
		}

		public void setEmployeeId(String employeeId) {
			this.employeeId = employeeId;
		}

		@Column
		public String getLabel() {
			return label;
		}

		public void setLabel(String label) {
			this.label = label;
		}
	}

	/**
	 * Interface-typed entity, exercising mapped getters, getters for columns the
	 * query does not select, a default method, and methods that are not getters.
	 */
	@Entity
	@Table(name = "person", schema = "s")
	public interface PersonView {
		@Id
		@Column(name = "EMPLID")
		String getEmployeeId();

		@Column
		String getLabel();

		String getMissing();

		int getCount();

		boolean isActive();

		String isNotAGetter();

		String value();

		String id();

		void setLabel(String label);

		/** Writable but not readable, so an immutable view exposes nothing for it. */
		void setWriteOnly(String writeOnly);

		default String describe() {
			return "person:" + getEmployeeId();
		}
	}

	private static IuDao daoOver(Map<String, Object> row) {
		final var jdbc = new Jdbc();
		return new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of(row))),
				transactionManager(Status.STATUS_NO_TRANSACTION), registry());
	}

	private static Map<String, Object> personRow(String employeeId, String label) {
		final var row = new LinkedHashMap<String, Object>();
		row.put("EMPLID", employeeId);
		row.put("LABEL", label);
		return row;
	}

	@Test
	public void testInterfaceEntityIgnoresColumnsItExposesNothingFor() {
		// A label the view has no readable member for is simply not carried.
		final var row = personRow("0000123", "seed");
		row.put("NOT_A_MEMBER", "ignored");
		final var view = daoOver(row).getBeanQuery(PersonView.class, List.of()).getSingleResult();
		assertEquals("PersonView{employeeId=0000123, label=seed}", view.toString());
	}

	@Test
	public void testInterfaceEntityIsAnImmutableViewOfItsRow() {
		final var view = daoOver(personRow("0000123", "seed")).getBeanQuery(PersonView.class, List.of())
				.getSingleResult();

		// Mapped columns answer from the snapshot, which outlives the closed cursor.
		assertEquals("0000123", view.getEmployeeId());
		assertEquals("seed", view.getLabel());
		assertEquals("person:0000123", view.describe());

		// Columns the query did not select answer with the return type's zero value.
		assertEquals(null, view.getMissing());
		assertEquals(0, view.getCount());
		assertEquals(false, view.isActive());

		// A read-only view cannot honor anything that is not a getter.
		assertThrows(UnsupportedOperationException.class, view::id);
		assertThrows(UnsupportedOperationException.class, view::value);
		assertThrows(UnsupportedOperationException.class, view::isNotAGetter);
		assertThrows(UnsupportedOperationException.class, () -> view.setLabel("other"));
	}

	@Test
	public void testInterfaceEntityResolvesItsMappingThroughTheProxy() {
		final var view = daoOver(personRow("0000123", "seed")).getBeanQuery(PersonView.class, List.of())
				.getSingleResult();

		// The proxy's own class carries no mapping, so writes must resolve the
		// interface it implements.
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry());
		final var delete = dao.getBeanDelete(view);
		assertTrue(delete.getQuery().startsWith("DELETE FROM s.person"), delete::getQuery);
		assertEquals(List.of("0000123"), List.copyOf((List<?>) delete.getArguments()));
		assertTrue(dao.getBeanUpdate(view).getQuery().startsWith("UPDATE s.person"), () -> "update");
	}

	@Test
	public void testInterfaceEntityComparesByResolvedValues() {
		final var view = daoOver(personRow("0000123", "seed")).getBeanQuery(PersonView.class, List.of())
				.getSingleResult();
		final var same = daoOver(personRow("0000123", "seed")).getBeanQuery(PersonView.class, List.of())
				.getSingleResult();
		final var other = daoOver(personRow("0000456", "seed")).getBeanQuery(PersonView.class, List.of())
				.getSingleResult();

		assertEquals("PersonView{employeeId=0000123, label=seed}", view.toString());
		assertEquals(view.hashCode(), same.hashCode());
		assertEquals(view, same);
		assertNotEquals(view, other);
		assertNotEquals(view, null);
		assertNotEquals(view, "not a proxy");
		// A proxy backed by some other handler is never equal.
		assertNotEquals(view, registry());
	}

	/** Mapped entirely on fields, with no accessors for the DAO to use. */
	@Entity
	@Table(name = "person", schema = "s")
	public static class FieldOnlyPerson {
		@Id
		@Column(name = "EMPLID")
		private String employeeId;

		@Column
		private String label;
	}

	/** Members whose stored form differs from the type they are declared as. */
	@Entity
	@Table(name = "person", schema = "s")
	public static class CoercedPerson {
		@Id
		@Column(name = "EMPLID")
		private String employeeId;

		@Column(name = "ACTIVE", columnDefinition = "CHAR(1)")
		private boolean active;

		@Column(name = "CREATED")
		private java.time.Instant created;

		@Column(name = "LABEL")
		@edu.iu.dao.SpaceForNull
		private String label;

		/** Numeric column whose declared SQL type is wider than the member. */
		@Column(name = "RANK", columnDefinition = "NUMBER(4)")
		private Integer rank;

		/** Character column mapped to a single char rather than a flag. */
		@Column(name = "GRADE", columnDefinition = "CHAR(1)")
		private char grade;
	}

	@Test
	public void testStoredValuesAreConvertedBackToTheirDeclaredTypes() {
		final var created = java.time.Instant.ofEpochMilli(1234L);
		final var row = new LinkedHashMap<String, Object>();
		row.put("EMPLID", "0000123");
		row.put("ACTIVE", "Y");
		row.put("CREATED", Timestamp.from(created));
		row.put("LABEL", " ");
		row.put("RANK", new java.math.BigDecimal("7"));
		row.put("GRADE", "A");

		final var person = daoOver(row).getBeanQuery(CoercedPerson.class, List.of()).getSingleResult();

		// Each is the reverse of what binding the same member would have written: a
		// character flag reads back as a boolean, a timestamp as an Instant, and the
		// single space standing in for null reads back as null.
		assertEquals("0000123", person.employeeId);
		assertEquals(true, person.active);
		assertEquals(created, person.created);
		assertEquals(null, person.label);

		// A column read as its wider declared SQL type still has to reach the member's
		// own type, or the write fails on a type mismatch.
		assertEquals(Integer.valueOf(7), person.rank);
		assertEquals('A', person.grade);
	}

	@Test
	public void testAdHocQueryOverAnUnmappedTypeUsesTheDefaultBuilder() {
		// getQuery documents that the target type need not be a mapped entity.
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(dataSourceReturning(jdbc.resultSet(List.of(Map.of("FIRST_NAME", "Ada")))),
				transactionManager(Status.STATUS_NO_TRANSACTION), registry());
		assertEquals("Ada", dao.getQuery(Bean.class, "select first_name").getFirstRecord().getFirstName());
	}

	@Test
	public void testFieldOnlyEntityIsPopulatedAndBoundThroughItsFields() {
		final var person = daoOver(personRow("0000123", "seed")).getBeanQuery(FieldOnlyPerson.class, List.of())
				.getSingleResult();

		// Read: the result set is written straight into the fields.
		assertEquals("0000123", person.employeeId);
		assertEquals("seed", person.label);

		// Write: the same fields supply the bind arguments.
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry());
		assertEquals(List.of("seed", "0000123"),
				List.copyOf((List<?>) dao.getBeanUpdate(person).getArguments()));
		assertEquals(List.of("0000123"), List.copyOf((List<?>) dao.getBeanDelete(person).getArguments()));
	}

	/**
	 * Entity whose stored value is a field, exposed through accessors that convert to
	 * a type no column holds.
	 */
	@Entity
	@Table(name = "person", schema = "s")
	public static class ConvertingPerson {
		@Id
		@Column(name = "EMPLID")
		private String employeeId;

		/** Stored as delimited text, exposed as the parsed list. */
		@Column(name = "LABEL")
		private String label;

		public List<String> getLabel() {
			return label == null ? List.of() : List.of(label.split(","));
		}

		public void setLabel(List<String> label) {
			this.label = String.join(",", label);
		}
	}

	@Test
	public void testFieldMappedColumnIsPopulatedAndBoundThroughItsFieldNotItsAccessors() {
		final var person = daoOver(personRow("0000123", "a,b")).getBeanQuery(ConvertingPerson.class, List.of())
				.getSingleResult();

		// Read: the column value is the field's, so writing it through the setter —
		// which takes the property's List — would fail on a type mismatch.
		assertEquals("a,b", person.label);
		assertEquals(List.of("a", "b"), person.getLabel());

		// Write: the same field supplies the bind argument, not the getter's List.
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION), registry());
		assertEquals(List.of("a,b", "0000123"), List.copyOf((List<?>) dao.getBeanUpdate(person).getArguments()));
	}

	@Test
	public void testMappedColumnNamesPopulateTheirProperties() {
		// The default SQL builder, so that column resolution runs against real entity
		// metadata rather than a stub.
		final var person = daoOver(personRow("0000123", "seed")).getBeanQuery(Person.class, List.of())
				.getSingleResult();

		assertEquals("0000123", person.getEmployeeId());
		assertEquals("seed", person.getLabel());
	}

	@Test
	public void testCursorEdgesAndJdbcFailuresSurfaceAsIllegalState() {
		final var jdbc = new Jdbc();
		final var dao = new JdbcDao(jdbc.dataSource(), transactionManager(0), registry(), builder());

		assertEquals(List.of("a", 1),
				List.copyOf((List<?>) dao.getStatement("update", List.of("a", 1)).getArguments()));

		// A short final page and an exhausted stream are normal cursor outcomes.
		try (var page = dao.getQuery(Bean.class, "select first_name, age")) {
			assertEquals(2, page.getResults(5).size());
			assertEquals(0, page.getResults(5).size());
		}
		assertEquals(0, dao.getQuery(Bean.class, "empty").getResultStream().count());
		assertThrows(EntityNotFoundException.class, () -> dao.getQuery(Bean.class, "empty").getFirstRecord());

		// Every driver failure is reported as IllegalStateException, whether it occurs
		// on execution, on the first fetch, or partway through a cursor.
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(dataSourceThrowingOn("executeUpdate"), transactionManager(0), registry(), builder())
						.getStatement("update").execute());
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(dataSourceThrowingOn("executeQuery"), transactionManager(0), registry(), builder())
						.getQuery(Bean.class, "select").getResults());
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(dataSourceReturning(failingCursor(0)), transactionManager(0), registry(), builder())
						.getQuery(Bean.class, "select").getResults());
		assertThrows(IllegalStateException.class,
				() -> new JdbcDao(dataSourceReturning(failingCursor(1)), transactionManager(0), registry(), builder())
						.getQuery(Bean.class, "select").getSingleResult());
	}

	/** JDBC chain whose statements fail on the named method. */
	private static DataSource dataSourceThrowingOn(String failing) {
		final var statement = proxy(PreparedStatement.class, (method, args) -> {
			if (failing.equals(method.getName()))
				throw new SQLException();
			return null;
		});
		final var connection = proxy(Connection.class,
				(method, args) -> "prepareStatement".equals(method.getName()) ? statement : null);
		return proxy(DataSource.class, (method, args) -> "getConnection".equals(method.getName()) ? connection : null);
	}

	/**
	 * Cursor yielding {@code rows} rows, then failing instead of reporting the end.
	 */
	private static ResultSet failingCursor(int rows) {
		final var read = new AtomicInteger();
		return proxy(ResultSet.class, (method, args) -> switch (method.getName()) {
		case "next" -> {
			if (read.getAndIncrement() >= rows)
				throw new SQLException();
			yield true;
		}
		case "getMetaData" -> proxy(ResultSetMetaData.class, (m, a) -> 0);
		default -> null;
		});
	}

	private static Object invoke(String name, Class<?>[] parameterTypes, Object... args) throws Throwable {
		final Method method = JdbcDao.class.getDeclaredMethod(name, parameterTypes);
		method.setAccessible(true);
		try {
			return method.invoke(null, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}

	private static DataSource failingDataSource() {
		return proxy(DataSource.class, (method, args) -> {
			if ("getConnection".equals(method.getName()))
				throw new SQLException();
			return null;
		});
	}

	private static TransactionManager throwingTransactionManager() {
		return proxy(TransactionManager.class, (method, args) -> {
			if ("getStatus".equals(method.getName()))
				throw new jakarta.transaction.SystemException();
			return null;
		});
	}

	private static ResultSet nullValueResultSet() {
		return proxy(ResultSet.class, (method, args) -> "getObject".equals(method.getName()) ? null : null);
	}

	private static ResultSet stringValueResultSet(String value) {
		return proxy(ResultSet.class, (method, args) -> "getObject".equals(method.getName()) ? value : null);
	}

	private static ResultSet booleanValueResultSet() {
		return proxy(ResultSet.class, (method, args) -> "getObject".equals(method.getName()) ? Boolean.TRUE : null);
	}

	/** Yields one row whose metadata cannot be read, failing column resolution. */
	private static ResultSet metadataFailingResultSet() {
		return proxy(ResultSet.class, (method, args) -> switch (method.getName()) {
		case "next" -> true;
		case "getMetaData" -> throw new SQLException();
		default -> null;
		});
	}

	/** Minimal JDBC chain whose every query returns the supplied result set. */
	private static DataSource dataSourceReturning(ResultSet resultSet) {
		return dataSourceReturning(resultSet, null);
	}

	private static DataSource dataSourceReturning(ResultSet resultSet, List<String> statements) {
		final var statement = proxy(PreparedStatement.class,
				(method, args) -> switch (method.getName()) {
				case "executeQuery" -> resultSet;
				case "executeUpdate" -> 1;
				default -> null;
				});
		final var connection = proxy(Connection.class, (method, args) -> {
			if (!"prepareStatement".equals(method.getName()))
				return null;
			if (statements != null)
				statements.add((String) args[0]);
			return statement;
		});
		return proxy(DataSource.class, (method, args) -> "getConnection".equals(method.getName()) ? connection : null);
	}

	private static ResultSet valueResultSet() {
		final var now = new Timestamp(0L);
		return proxy(ResultSet.class, (method, args) -> switch (method.getName()) {
		case "getString" -> args[0] instanceof Integer ? "s" : "x";
		case "getBytes" -> new byte[] { 1, 2 };
		case "getCharacterStream" -> new StringReader("r");
		case "getDate" -> new Date(0L);
		case "getTime" -> new Time(0L);
		case "getTimestamp" -> now;
		case "getObject" -> Integer.valueOf(4);
		default -> null;
		});
	}

	/** Keyed on two fields, one of them a URI, with no setters. */
	@Entity
	@Table(name = "field_keyed", schema = "s")
	public static class FieldKeyed {
		@Id
		@Column
		private String name;
		@Id
		@Column
		private java.net.URI uri;
		@Column
		private String other;
	}

	/** Declares a key that a subclass inherits. */
	public static class KeyedBase {
		@Id
		@Column
		private String id;
	}

	/** Maps its key through a superclass. */
	@Entity
	@Table(name = "inherited", schema = "s")
	public static class InheritsKey extends KeyedBase {
		@Column
		private String name;
	}

	/** A record cannot be populated. */
	@Entity
	@Table(name = "keyed_record", schema = "s")
	public record KeyedRecord(@Id @Column String id) {
	}

	/** A mapped key setter that refuses the value supplied while creating a bean. */
	@Entity
	@Table(name = "throwing_key", schema = "s")
	public static class ThrowingKeyBean {
		@Id
		@Column
		public String getId() {
			return null;
		}

		public void setId(String id) {
			throw new IllegalStateException(id);
		}
	}

	/** A computed key cannot be populated because it has neither setter nor field. */
	@Entity
	@Table(name = "computed_key", schema = "s")
	public static class ComputedKeyBean {
		@Id
		@Column
		public String getId() {
			return "computed";
		}
	}

	@Test
	public void testReadsAndWritesKeysTheWayTheMappingDoes() {
		final var dao = new JdbcDao(new Jdbc().dataSource(), transactionManager(Status.STATUS_NO_TRANSACTION),
				registry(), new IuSqlBuilderImpl());

		// mapped on the getter, written through the setter
		assertEquals(List.of("firstName"), edu.iu.IuIterable.stream(dao.getPrimaryKeyProperties(Bean.class)).toList());
		final var bean = dao.newBean(Bean.class, Map.of("firstName", "Ada"));
		assertEquals("Ada", bean.getFirstName());
		assertEquals(0, bean.getAge());
		assertEquals(Map.of("firstName", "Ada"), dao.getBeanKey(bean));

		// mapped on fields with no setters, composite, and read back as held
		final var uri = java.net.URI.create("https://example.edu/");
		final var fieldKeyed = dao.newBean(FieldKeyed.class, Map.of("name", "a", "uri", uri));
		assertEquals(List.of("name", "uri"), List.copyOf(dao.getBeanKey(fieldKeyed).keySet()));
		assertEquals(uri, dao.getBeanKey(fieldKeyed).get("uri"));
		assertEquals(null, fieldKeyed.other);

		// inherited from a superclass
		final var inherited = dao.newBean(InheritsKey.class, Map.of("id", "k"));
		assertEquals(Map.of("id", "k"), dao.getBeanKey(inherited));

		// a null key value for a primitive member is left at its default
		final Map<String, Object> nullKey = new HashMap<>();
		nullKey.put("id", null);
		assertEquals(0L, dao.newBean(KeyOnlyBean.class, nullKey).getId());
		final Map<String, Object> nullStringKey = new HashMap<>();
		nullStringKey.put("firstName", null);
		assertEquals(null, dao.newBean(Bean.class, nullStringKey).getFirstName());
		assertEquals(7L, dao.newBean(KeyOnlyBean.class, Map.of("id", 7L)).getId());

		assertThrows(IllegalArgumentException.class, () -> dao.newBean(Bean.class, Map.of("age", 3)));
		assertThrows(IllegalArgumentException.class, () -> dao.newBean(KeyedRecord.class, Map.of("id", "r")));
		assertThrows(IllegalArgumentException.class, () -> dao.newBean(IuDao.class, Map.of()));
		assertThrows(IllegalArgumentException.class, () -> dao.newBean(ThrowingKeyBean.class, Map.of("id", "x")));
		assertThrows(IllegalArgumentException.class, () -> dao.newBean(ComputedKeyBean.class, Map.of("id", "x")));
		assertThrows(NullPointerException.class, () -> dao.getBeanKey(null));
	}

	private static IuSqlBuilder builder() {
		return proxy(IuSqlBuilder.class, (method, args) -> switch (method.getName()) {
		case "getSelectStatement", "getOrderedSelectStatement" -> "bean";
		case "getBeanKeyCriteria" -> List.of("id = ?");
		case "getBeanKeyArgs" -> List.of(1);
		case "getUpdateProperties" -> {
			if (args.length == 2 && args[1] != null)
				((java.util.function.Supplier<?>) args[1]).get();
			yield List.of("firstName");
		}
		case "getUpdateStatement" -> "update thing set first_name=?";
		case "getUpdateArguments" -> List.of("name", 1);
		case "getInsertStatement" -> "insert into thing values(?)";
		case "getInsertArguments" -> List.of("name");
		case "getDeleteStatement" -> "delete from thing where id=?";
		case "getDeleteArguments" -> List.of(1);
		// Mapped only for FIRST_NAME, so that both the @Column-mapped and the
		// lexical fallback resolution paths are exercised by one query.
		case "getPropertyNameFromBean" -> "FIRST_NAME".equals(args[1]) ? "firstName" : null;
		default -> throw new UnsupportedOperationException(method.getName());
		});
	}

	private static IuSqlBuilder unchangedBuilder() {
		return proxy(IuSqlBuilder.class, (method, args) -> {
			if ("getUpdateProperties".equals(method.getName()))
				return List.of();
			if ("getUpdateStatement".equals(method.getName()))
				throw new edu.iu.dao.IuSqlUnchangedException();
			throw new UnsupportedOperationException(method.getName());
		});
	}

	private static TransactionManager transactionManager(int status) {
		return proxy(TransactionManager.class, (method, args) -> "getStatus".equals(method.getName()) ? status : null);
	}

	private static TransactionSynchronizationRegistry registry() {
		return registry(new HashMap<>());
	}

	private static TransactionSynchronizationRegistry registry(Map<Object, Object> resources) {
		return proxy(TransactionSynchronizationRegistry.class, (method, args) -> switch (method.getName()) {
		case "getResource" -> resources.get(args[0]);
		case "putResource" -> resources.put(args[0], args[1]);
		default -> null;
		});
	}

	@FunctionalInterface
	private interface Call {
		Object call(java.lang.reflect.Method method, Object[] args) throws Throwable;
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Call call) {
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, method, args) -> {
			if (method.getDeclaringClass() == Object.class)
				return method.getName().equals("toString") ? type.getSimpleName() : null;
			final var result = call.call(method, args == null ? new Object[0] : args);
			if (result != null || !method.getReturnType().isPrimitive())
				return result;
			if (method.getReturnType() == boolean.class)
				return false;
			if (method.getReturnType() == int.class)
				return 0;
			if (method.getReturnType() == long.class)
				return 0L;
			return 0;
		});
	}

	private static final class Jdbc {
		private final AtomicInteger prepared = new AtomicInteger();
		private final AtomicInteger closed = new AtomicInteger();
		private final Map<Integer, Object> bound = new HashMap<>();
		private int updateCount = 1;
		private boolean updateAbsent;

		private DataSource dataSource() {
			return proxy(DataSource.class,
					(method, args) -> "getConnection".equals(method.getName()) ? connection() : null);
		}

		private Connection connection() {
			return proxy(Connection.class, (method, args) -> switch (method.getName()) {
			case "prepareStatement" -> statement((String) args[0]);
			case "getMetaData" -> metadata();
			case "close" -> {
				closed.incrementAndGet();
				yield null;
			}
			default -> null;
			});
		}

		private PreparedStatement statement(String sql) {
			prepared.incrementAndGet();
			return proxy(PreparedStatement.class, (method, args) -> switch (method.getName()) {
			case "setObject", "setBytes", "setClob", "setCharacterStream" -> {
				bound.put((Integer) args[0], args[1]);
				yield null;
			}
			case "executeUpdate" -> updateAbsent && sql.startsWith("update") ? 0 : updateCount;
			case "executeQuery" -> resultSet(sql.contains("empty") ? List.of()
					: (sql.equals("bean") || sql.equals("select 1")) ? List.of(row("Ada", 37))
							: List.of(row("Ada", 37), row("Grace", 42)));
			case "close" -> {
				closed.incrementAndGet();
				yield null;
			}
			default -> null;
			});
		}

		private DatabaseMetaData metadata() {
			return proxy(DatabaseMetaData.class, (method, args) -> switch (method.getName()) {
			case "getSearchStringEscape" -> "\\";
			case "getTables" -> resultSet("missing".equalsIgnoreCase((String) args[2]) ? List.of()
					: List.of(Map.of("TABLE_NAME", "THING", "TABLE_TYPE", "TABLE")));
			case "getColumns" -> resultSet(List.of(Map.of("COLUMN_NAME", "ID", "DATA_TYPE", 4, "TYPE_NAME", "INTEGER",
					"COLUMN_SIZE", 8, "DECIMAL_DIGITS", 0, "NUM_PREC_RADIX", 10)));
			default -> null;
			});
		}

		private static Map<String, Object> row(String name, int age) {
			final var row = new HashMap<String, Object>();
			row.put("FIRST_NAME", name);
			row.put("AGE", age);
			return row;
		}

		private ResultSet resultSet(List<Map<String, Object>> rows) {
			final var index = new AtomicInteger(-1);
			return proxy(ResultSet.class, (method, args) -> switch (method.getName()) {
			case "next" -> index.incrementAndGet() < rows.size();
			case "getMetaData" -> resultSetMetadata(
					rows.isEmpty() ? List.of("FIRST_NAME", "AGE") : new ArrayList<>(rows.get(0).keySet()));
			case "getObject" -> rows.get(index.get()).get(column(rows, args[0]));
			// Absent keys read as null rather than "null", so that metadata rows without
			// a catalog or schema behave the way a real driver's do.
			case "getString" -> java.util.Objects.toString(rows.get(index.get()).get(column(rows, args[0])), null);
			case "getInt" -> rows.get(index.get()).get(column(rows, args[0]));
			case "close" -> {
				closed.incrementAndGet();
				yield null;
			}
			default -> null;
			});
		}

		private static String column(List<Map<String, Object>> rows, Object value) {
			if (value instanceof String name)
				return name;
			final var columns = rows.isEmpty() ? List.of("FIRST_NAME", "AGE") : new ArrayList<>(rows.get(0).keySet());
			return columns.get((Integer) value - 1);
		}

		private static ResultSetMetaData resultSetMetadata(List<String> columns) {
			return proxy(ResultSetMetaData.class, (method, args) -> switch (method.getName()) {
			case "getColumnCount" -> columns.size();
			case "getColumnLabel" -> columns.get((Integer) args[0] - 1);
			default -> null;
			});
		}
	}
}
