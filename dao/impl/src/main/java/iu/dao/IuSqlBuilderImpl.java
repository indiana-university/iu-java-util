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

import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import edu.iu.IuIterable;
import edu.iu.IuObject;
import edu.iu.dao.IuSqlBuilder;
import jakarta.persistence.EntityNotFoundException;

/**
 * Default {@link IuSqlBuilder} implementation.
 */
public class IuSqlBuilderImpl implements IuSqlBuilder {

	/**
	 * Default constructor.
	 */
	public IuSqlBuilderImpl() {
	}

	@Override
	public String getTableAlias(Class<?> entityClass, String table) {
		return EntityMetaData.of(entityClass).resolveAlias(table);
	}

	@Override
	public Iterable<String> getPrimaryKeyProperties(Class<?> entityClass) {
		return IuIterable.map(EntityMetaData.of(entityClass).idColumns, c -> c.propertyName);
	}

	@Override
	public String getSelectAndFromClause(Class<?> entityClass) {
		return EntityMetaData.of(entityClass).getSelectAndFromClause(null);
	}

	@Override
	public String getSelectAndFromClause(Class<?> entityClass, Iterable<String> props) {
		return EntityMetaData.of(entityClass).getSelectAndFromClause(props);
	}

	@Override
	public String getSelectStatement(Class<?> entityClass, Iterable<String> where) {
		return EntityMetaData.of(entityClass).getSelectStatement(null, where, null, false);
	}

	@Override
	public String getOrderedSelectStatement(Class<?> entityClass, Iterable<String> where, Iterable<String> order) {
		return EntityMetaData.of(entityClass).getSelectStatement(null, where, order, false);
	}

	@Override
	public String getSelectStatement(Class<?> entityClass, Iterable<String> props, Iterable<String> where) {
		return EntityMetaData.of(entityClass).getSelectStatement(props, where, null, false);
	}

	/**
	 * Resolves a key-parameter name to the mapped column it names.
	 *
	 * <p>
	 * A parameter name is never emitted as SQL. It must name a mapped property, or
	 * the physical column of one, and the reference emitted is the mapping's own.
	 * </p>
	 *
	 * @param entity entity metadata
	 * @param name   property or column name
	 * @return mapped column
	 * @throws IllegalArgumentException if the name is neither
	 */
	private static ColumnMetaData requireColumn(EntityMetaData entity, String name) {
		final var column = entity.resolveColumn(name);
		if (column == null)
			throw new IllegalArgumentException(
					"Unknown property or column " + name + " for " + entity.entityClass.getName());
		return column;
	}

	/**
	 * Brings the parameters of a load to the canonical form a write of the same row
	 * names it by.
	 *
	 * <p>
	 * A write names a row by {@link #getForSql(Object, String)} of each primary-key
	 * property. A load may name the same row by a column name instead of a
	 * property, by an {@link Integer} for a {@code long} key, by a URI's text, and
	 * so on. Each parameter is resolved to its column, converted to the member's
	 * type as a value read from the database would be, and prepared for binding as
	 * {@link #getForSql(Object, String)} prepares it.
	 * </p>
	 *
	 * <p>
	 * Text bound to a column declared fixed-width {@code CHAR} has a canonical form
	 * only when it fills the declared width. The column pads shorter text with
	 * blanks, and whether a shorter value matches the padded one depends on the
	 * database and on how the value is bound, so neither a load nor a write by
	 * such a value can be said to name the row; dropping or adding blanks here
	 * would change what is bound.
	 * </p>
	 *
	 * <p>
	 * The canonical value must bind the same as the value it was derived from, so
	 * a read by the canonical parameters finds what a read by the original ones
	 * would. A parameter that fails that, or cannot be converted, or is null or a
	 * collection, leaves the parameters without a canonical form, as does any set
	 * of parameters that is not exactly the primary key.
	 * </p>
	 *
	 * @param entityClass entity type
	 * @param idParams    load parameters, by property or column name
	 * @return canonical parameters by primary-key property name, in mapping order;
	 *         null when there is no canonical form
	 * @throws IllegalArgumentException if a parameter names no mapped property or
	 *                                  column
	 */
	Map<String, Object> canonicalKey(Class<?> entityClass, Map<String, ?> idParams) {
		final var entity = EntityMetaData.of(entityClass);
		final Map<String, Object> byProperty = new LinkedHashMap<>();
		for (final var entry : idParams.entrySet()) {
			final var column = requireColumn(entity, entry.getKey());
			if (column.id == null)
				return null;

			final var canonical = canonicalValue(column, entry.getValue());
			if (canonical == null //
					|| byProperty.put(column.propertyName, canonical) != null)
				return null;
		}

		final Map<String, Object> key = new LinkedHashMap<>();
		for (final var idColumn : entity.idColumns) {
			final var value = byProperty.get(idColumn.propertyName);
			if (value == null)
				return null;
			key.put(idColumn.propertyName, value);
		}
		return key.isEmpty() ? null : key;
	}

	/**
	 * Brings one key value to the canonical form {@link #canonicalKey(Class, Map)}
	 * describes.
	 *
	 * @param column key column
	 * @param value  value as supplied
	 * @return canonical value; null when there is none
	 */
	static Object canonicalValue(ColumnMetaData column, Object value) {
		if (value == null //
				|| value instanceof Iterable)
			return null;

		final Object converted;
		try {
			converted = column.normalizeResult(value);
		} catch (RuntimeException e) {
			return null;
		}
		if (!DaoUtils.autobox(column.javaType).isInstance(converted))
			return null;

		final var canonical = column.normalizeArgument(converted);
		if (!sameBinding(column.normalizeArgument(value), canonical))
			return null;

		// whether text shorter than a fixed-width column matches the blanks the
		// column pads it with is the database's to decide, so such text names no
		// row this layer can identify; text filling the width is stored as bound
		if (canonical instanceof String text) {
			final var width = fixedCharWidth(column);
			if (width > 0 //
					&& text.codePointCount(0, text.length()) != width)
				return null;
		}
		return canonical;
	}

	/**
	 * Determines whether two prepared values bind the same.
	 *
	 * @param a value prepared from the parameter as supplied
	 * @param b canonical value
	 * @return true when equal, or both integral and numerically equal
	 */
	static boolean sameBinding(Object a, Object b) {
		if (Objects.equals(a, b))
			return true;
		return integral(a) //
				&& integral(b) //
				&& ((Number) a).longValue() == ((Number) b).longValue();
	}

	/**
	 * Determines whether a value is a whole number no wider than {@code long}.
	 *
	 * @param value value
	 * @return true for a {@link Long}, {@link Integer}, {@link Short} or
	 *         {@link Byte}
	 */
	static boolean integral(Object value) {
		return value instanceof Long //
				|| value instanceof Integer //
				|| value instanceof Short //
				|| value instanceof Byte;
	}

	/**
	 * Reads the width of a column declared as fixed-width character data, which
	 * the database pads with trailing blanks.
	 *
	 * @param column column
	 * @return declared length when the column definition is {@code CHAR},
	 *         {@code CHARACTER} or {@code NCHAR} with a length; 1 for one of those
	 *         without a length; 0 for any other column
	 */
	static int fixedCharWidth(ColumnMetaData column) {
		if (column.column == null)
			return 0;

		final var matcher = FIXED_CHAR.matcher(column.column.columnDefinition().trim().toUpperCase(Locale.ROOT));
		if (!matcher.matches())
			return 0;

		final var width = matcher.group(1);
		return width == null ? 1 : Integer.parseInt(width);
	}

	private static final Pattern FIXED_CHAR = Pattern
			.compile("N?CHAR(?:ACTER)?(?:\\s*\\(\\s*(\\d{1,9})\\s*\\))?");

	@Override
	public Iterable<String> getBeanKeyCriteria(Class<?> entityClass, Map<String, ?> properties) {
		final var entity = EntityMetaData.of(entityClass);
		return IuIterable.map(properties.entrySet(), entry -> {
			final var column = requireColumn(entity, entry.getKey());
			final var reference = column.reference();

			if (entry.getValue() == null)
				if (column.spaceForNull)
					return reference + " = ' '";
				else
					return reference + " IS NULL";
			else if (entry.getValue() instanceof Iterable i) {
				final var sb = new StringBuilder(reference).append(" IN (");

				var first = true;
				final var iter = i.iterator();
				if (!iter.hasNext())
					throw new EntityNotFoundException("empty iterator in criteria for " + entry.getKey());

				while (iter.hasNext()) {
					if (first)
						first = false;
					else
						sb.append(',');
					sb.append('?');

					iter.next();
				}

				sb.append(')');
				return sb.toString();
			} else
				return reference + " = ?";
		});
	}

	@Override
	public Iterable<?> getBeanKeyArgs(Class<?> entityClass, Map<String, ?> properties) {
		final var entity = EntityMetaData.of(entityClass);

		final List<Object> args = new ArrayList<>();
		for (final var entry : properties.entrySet()) {
			// Null entries are matched by a literal in the criteria rather than a
			// placeholder, so skipping them here is what keeps the two aligned.
			final var value = entry.getValue();
			if (value == null)
				continue;

			final var column = requireColumn(entity, entry.getKey());
			if (value instanceof Iterable i)
				for (final var v : i)
					args.add(column.normalizeArgument(v));
			else
				args.add(column.normalizeArgument(value));
		}

		return args::iterator;
	}

	@Override
	public Iterable<String> getUpdateProperties(Object entity) {
		return IuIterable.map(
				EntityMetaData.of(Objects.requireNonNull(entity, "entity").getClass()).primaryNonIdColumns,
				c -> c.propertyName);
	}

	@Override
	public Iterable<String> getUpdateProperties(Object entity, Object original) {
		if (original == null)
			return getUpdateProperties(entity);

		final var meta = EntityMetaData.of(Objects.requireNonNull(entity, "entity").getClass());
		final Queue<String> properties = new ArrayDeque<>();
		for (final var column : meta.primaryNonIdColumns) {
			final var currentValue = DaoUtils.getPropertyValue(entity, column);
			final var originalValue = DaoUtils.getPropertyValue(original, column);
			if (!IuObject.equals(currentValue, originalValue))
				properties.offer(column.propertyName);
		}
		return properties::iterator;
	}

	@Override
	public Iterable<String> getUpdateProperties(Object entity, Supplier<Object> passive) {
		return getUpdateProperties(entity, passive == null ? null : passive.get());
	}

	@Override
	public Iterable<?> getUpdateArguments(Object entity, Iterable<String> properties) {
		final var meta = EntityMetaData.of(Objects.requireNonNull(entity, "entity").getClass());
		final Collection<Object> args = new ArrayList<>();

		for (final var property : properties) {
			final var column = meta.requirePrimaryColumn(property);
			args.add(column.normalizeArgument(DaoUtils.getPropertyValue(entity, column)));
		}

		for (final var idColumn : meta.idColumns)
			args.add(idColumn.normalizeArgument(DaoUtils.getPropertyValue(entity, idColumn)));

		return args::iterator;
	}

	@Override
	public String getUpdateStatement(Class<?> entityClass, Iterable<String> properties) {
		return EntityMetaData.of(entityClass).getUpdateStatement(properties);
	}

	@Override
	public Iterable<?> getDeleteArguments(Object entity) {
		final var meta = EntityMetaData.of(Objects.requireNonNull(entity, "entity").getClass());
		final Collection<Object> args = new ArrayList<>();

		for (final var idColumn : meta.idColumns)
			args.add(idColumn.normalizeArgument(DaoUtils.getPropertyValue(entity, idColumn)));

		return args::iterator;
	}

	@Override
	public String getDeleteStatement(Class<?> entityClass) {
		return EntityMetaData.of(entityClass).getDeleteStatement();
	}

	@Override
	public String getInsertStatement(Class<?> entityClass) {
		return EntityMetaData.of(entityClass).getInsertStatement();
	}

	@Override
	public Iterable<?> getInsertArguments(Object entity) {
		final var meta = EntityMetaData.of(Objects.requireNonNull(entity, "entity").getClass());
		final Collection<Object> args = new ArrayList<>();

		for (final var column : meta.primaryColumns)
			args.add(column.normalizeArgument(DaoUtils.getPropertyValue(entity, column)));

		return args::iterator;
	}

	@Override
	public Object getForSql(Object entity, String propertyName) {
		final var meta = EntityMetaData.of(Objects.requireNonNull(entity, "entity").getClass());
		final var column = meta.resolveColumn(propertyName);
		if (column == null)
			throw new IllegalArgumentException("Unknown property " + propertyName + " for " + entity.getClass());
		return column.normalizeArgument(DaoUtils.getPropertyValue(entity, column));
	}

	@Override
	public String getLiteral(Object o) {
		if (o == null)
			return "NULL";
		if (o instanceof String s)
			return DaoUtils.singleQuoted(s);
		if (o instanceof Date date)
			return "DATE '" + date.toLocalDate() + "'";
		if (o instanceof Timestamp timestamp)
			return DaoUtils.literalFromDate(timestamp);
		if (o instanceof java.util.Date date)
			return DaoUtils.literalFromDate(date);
		if (o instanceof Boolean b)
			return b.booleanValue() ? "'Y'" : "'N'";
		if (o instanceof Number n)
			return n.toString();
		throw new UnsupportedOperationException("Unsupported literal type " + o.getClass());
	}

	@Override
	public Iterable<String> getLiterals(Iterable<Object> o) {
		return o == null ? IuIterable.empty() : IuIterable.map(o, this::getLiteral);
	}

	@Override
	public String getWhereClause(Iterable<String> whereClause) {
		return DaoUtils.buildWhere(whereClause);
	}

	@Override
	public String getInCriteria(String leftHandSide, Iterable<String> matchCriteria) {
		return leftHandSide + " IN (" + String.join(", ", matchCriteria) + ")";
	}

	@Override
	public String getMultipartKeyListMatch(Iterable<String> leftHandSides, Iterable<Iterable<String>> match) {
		Queue<Iterator<String>> valueQueue = new ArrayDeque<>();
		for (Iterable<String> m : match) {
			Iterator<String> i = m.iterator();
			if (!i.hasNext())
				throw new IllegalArgumentException("No values to match against");
			valueQueue.offer(i);
		}

		final var sb = new StringBuilder();
		boolean firstValue = true;
		boolean done = false;
		while (!done) {
			if (firstValue) {
				sb.append('(');
				firstValue = false;
			} else
				sb.append("\n    OR ");

			Boolean hasNextRow = null;
			boolean firstColumn = true;
			Iterator<Iterator<String>> valueIterator = valueQueue.iterator();
			for (String left : leftHandSides) {
				if (!valueIterator.hasNext())
					throw new IllegalArgumentException("Match criteria column count does not match left-hand sides");
				Iterator<String> rightValues = valueIterator.next();

				if (firstColumn) {
					sb.append('(');
					firstColumn = false;
				} else
					sb.append(" AND ");

				sb.append(left);
				String right = rightValues.next();
				if (right == null)
					sb.append(" IS NULL");
				else
					sb.append(" = ").append(right);

				final boolean colHasNext = rightValues.hasNext();
				if (hasNextRow == null)
					hasNextRow = colHasNext;
				else if (hasNextRow.booleanValue() != colHasNext)
					throw new IllegalArgumentException("Mismatched match criteria lengths");
			}

			if (firstColumn)
				throw new IllegalArgumentException("At least one left-hand side is required");
			if (valueIterator.hasNext())
				throw new IllegalArgumentException("Match criteria column count does not match left-hand sides");

			done = !hasNextRow.booleanValue();

			sb.append(')');
		}
		sb.append(')');
		return sb.toString();
	}

	@Override
	public String getColumnMatchCriteria(Class<?> entityClass, String col, Iterable<String> matchList) {
		return EntityMetaData.of(entityClass).getColumnMatchCriteria(col, matchList);
	}

	@Override
	public String getJoinedColumnMatchCriteria(Class<?> entityClass, String tab, String col,
			Iterable<String> matchList) {
		return EntityMetaData.of(entityClass).getJoinedColumnMatchCriteria(tab, col, matchList);
	}

	@Override
	public String getColumnCompareCriteria(Class<?> entityClass, String col, String comp, Iterable<String> matchList) {
		return EntityMetaData.of(entityClass).getColumnCompareCriteria(col, comp, matchList);
	}

	@Override
	public String getJoinedColumnCompareCriteria(Class<?> entityClass, String tab, String col, String comp,
			Iterable<String> matchList) {
		return EntityMetaData.of(entityClass).getJoinedColumnCompareCriteria(tab, col, comp, matchList);
	}

	@Override
	public String getEffectiveDateCriteria(Class<?> entityClass, String effectiveDatedColumnName) {
		return getAsOfEffectiveDateCriteria(entityClass, effectiveDatedColumnName, "CURRENT_DATE");
	}

	@Override
	public String getAsOfEffectiveDateCriteria(Class<?> entityClass, String effectiveDatedColumnName, String asOfDate) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildEffectiveDateCriteria(entity.primaryTable.alias, effectiveDatedColumnName, asOfDate, false,
				entity.effectiveDateKeyColumns(effectiveDatedColumnName, new String[0], new String[0]));
	}

	@Override
	public String getEffectiveDateSeqCriteria(Class<?> entityClass, String effectiveDatedColumnName, String seqcol) {
		return getAsOfEffectiveDateSeqCriteria(entityClass, effectiveDatedColumnName, seqcol, "CURRENT_DATE");
	}

	@Override
	public String getAsOfEffectiveDateSeqCriteria(Class<?> entityClass, String effectiveDatedColumnName,
			String sequenceColumnName, String asOfDate) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildEffectiveDateSeqCriteria(entity.primaryTable.alias, effectiveDatedColumnName,
				sequenceColumnName, asOfDate,
				entity.effectiveDateKeyColumns(effectiveDatedColumnName, new String[0], new String[0]));
	}

	@Override
	public String getMaxDateCriteria(Class<?> entityClass, String maxDateColumn) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildMaxDateCriteria(entity.primaryTable.alias, maxDateColumn,
				entity.effectiveDateKeyColumns(maxDateColumn, new String[0], new String[0]));
	}

	@Override
	public String getFutureEffectiveDateCriteria(Class<?> entityClass, String effectiveDatedColumnName,
			String asOfDate) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildEffectiveDateCriteria(entity.primaryTable.alias, effectiveDatedColumnName, asOfDate, true,
				entity.effectiveDateKeyColumns(effectiveDatedColumnName, new String[0], new String[0]));
	}

	@Override
	public String getJoinedEffectiveDateCriteria(Class<?> entityClass, String table, String effectiveDatedColumnName,
			Iterable<String> idColumnNames) {
		return getJoinedAsOfEffectiveDateCriteria(entityClass, table, effectiveDatedColumnName, "CURRENT_DATE",
				idColumnNames);
	}

	@Override
	public String getJoinedFutureEffectiveDateCriteria(Class<?> entityClass, String table,
			String effectiveDatedColumnName, Iterable<String> idColumnNames) {
		return getJoinedFutureEffectiveDateCriteria(entityClass, table, effectiveDatedColumnName, "CURRENT_DATE",
				idColumnNames);
	}

	@Override
	public String getJoinedFutureEffectiveDateCriteria(Class<?> entityClass, String table,
			String effectiveDatedColumnName, String asOfDate, Iterable<String> idColumnNames) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildEffectiveDateCriteria(entity.resolveAlias(table), effectiveDatedColumnName, asOfDate, true,
				idColumnNames);
	}

	@Override
	public String getJoinedAsOfEffectiveDateCriteria(Class<?> entityClass, String table,
			String effectiveDatedColumnName, String asOfDate, Iterable<String> idColumnNames) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildEffectiveDateCriteria(entity.resolveAlias(table), effectiveDatedColumnName, asOfDate, false,
				idColumnNames);
	}

	@Override
	public String getJoinedAsOfEffectiveDateSeqCriteria(Class<?> entityClass, String table,
			String effectiveDatedColumnName, String seqcol, String asOfDate, Iterable<String> idColumnNames) {
		final var entity = EntityMetaData.of(entityClass);
		return entity.buildEffectiveDateSeqCriteria(entity.resolveAlias(table), effectiveDatedColumnName, seqcol,
				asOfDate, idColumnNames);
	}

	@Override
	public String buildForUpdateCursorQueryFromBean(Class<?> entityClass, Iterable<String> whereClauses) {
		return EntityMetaData.of(entityClass).getSelectStatement(null, whereClauses, null, true);
	}

	@Override
	public Map<String, Object> mapIdColumnsToSqlTypes(Object entity) {
		final var entityClass = entity instanceof Class<?> clazz ? clazz : entity.getClass();
		final var meta = EntityMetaData.of(entityClass);
		final var map = new LinkedHashMap<String, Object>();
		for (final var column : meta.idColumns)
			map.put(column.columnName, meta.resolveColumn(column.propertyName).sqlType);
		return map;
	}

	@Override
	public Map<String, Object> mapColumnsToSqlTypes(Object entity) {
		final var entityClass = entity instanceof Class<?> clazz ? clazz : entity.getClass();
		final var meta = EntityMetaData.of(entityClass);
		final var map = new LinkedHashMap<String, Object>();
		for (final var column : meta.columns.values())
			if (column.columnName != null)
				map.put(column.columnName, meta.resolveColumn(column.propertyName).sqlType);
		return map;
	}

	@Override
	public String buildWhereClause(Iterable<?> entities) {
		if (entities == null)
			return null;

		final Queue<String> disjuncts = new ArrayDeque<>();
		Class<?> entityClass = null;
		EntityMetaData meta = null;
		for (final var entity : entities) {
			if (entity == null)
				continue;

			if (meta == null) {
				entityClass = entity.getClass();
				meta = EntityMetaData.of(entityClass);
				if (!meta.idColumns.iterator().hasNext())
					return null;
			}

			entityClass.cast(entity);

			final Queue<String> criteria = new ArrayDeque<>();
			for (final var idColumn : meta.idColumns) {
				final var value = DaoUtils.getPropertyValue(entity, idColumn);
				criteria.offer(idColumn.reference() + (value == null ? " IS NULL" : " = " + getLiteral(value)));
			}

			disjuncts.add("(" + String.join(" AND ", criteria) + ")");
		}

		if (disjuncts.isEmpty())
			return null;

		return disjuncts.size() > 1 //
				? "(" + String.join(" OR ", disjuncts) + ")"
				: String.join(" OR ", disjuncts);
	}

	@Override
	public String getPropertyNameFromBean(Class<?> entityClass, String columnName) {
		// Resolved leniently: this asks whether a column maps, and "nothing maps" is a
		// valid answer for a type that was never meant to be an entity.
		return EntityMetaData.resolve(entityClass).columnToPropertyNames.get(DaoUtils.normalizeName(columnName));
	}
}
