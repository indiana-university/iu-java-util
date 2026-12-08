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
package edu.iu.dao;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Builds SQL statements and related metadata for JPA-annotated beans.
 */
public interface IuSqlBuilder {

	/**
	 * Gets the generated alias for a mapped table.
	 *
	 * @param entityClass entity class
	 * @param table       mapped table name, qualified table name, or known alias
	 * @return table alias
	 */
	String getTableAlias(Class<?> entityClass, String table);

	/**
	 * Gets the mapped primary-key property names.
	 *
	 * @param entityClass entity class
	 * @return primary-key property names
	 */
	Iterable<String> getPrimaryKeyProperties(Class<?> entityClass);

	/**
	 * Builds the default {@code SELECT ... FROM ...} clause for the entity.
	 *
	 * @param entityClass entity class
	 * @return select and from clause
	 */
	String getSelectAndFromClause(Class<?> entityClass);

	/**
	 * Builds the {@code SELECT ... FROM ...} clause for the supplied properties.
	 *
	 * @param entityClass entity class
	 * @param props       properties or mapped SQL expressions to include
	 * @return select and from clause
	 */
	String getSelectAndFromClause(Class<?> entityClass, Iterable<String> props);

	/**
	 * Builds a select statement.
	 *
	 * <p>
	 * <strong>Security:</strong> {@code where} entries are incorporated verbatim in
	 * the generated SQL. Callers MUST ensure each entry is application-controlled
	 * SQL or a predicate built from bind placeholders rather than unsanitized user
	 * input.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param where       where conditions
	 * @return select statement
	 */
	String getSelectStatement(Class<?> entityClass, Iterable<String> where);

	/**
	 * Builds an ordered select statement.
	 *
	 * <p>
	 * <strong>Security:</strong> {@code where} and {@code order} entries are
	 * incorporated verbatim in the generated SQL. Callers MUST ensure each entry
	 * is application-controlled SQL and never unsanitized user input.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param where       where conditions
	 * @param order       order expressions
	 * @return select statement
	 */
	String getOrderedSelectStatement(Class<?> entityClass, Iterable<String> where, Iterable<String> order);

	/**
	 * Builds a select statement for explicit properties.
	 *
	 * <p>
	 * <strong>Security:</strong> {@code props} and {@code where} entries are
	 * incorporated verbatim in the generated SQL. Callers MUST ensure each entry
	 * is application-controlled SQL and never unsanitized user input.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param props       selected properties
	 * @param where       where conditions
	 * @return select statement
	 */
	String getSelectStatement(Class<?> entityClass, Iterable<String> props, Iterable<String> where);

	/**
	 * Builds one key criterion for each supplied property.
	 *
	 * <p>
	 * Each key must name a mapped bean property, or the physical column of one
	 * (case-insensitively), and the criterion uses that mapping's own qualified
	 * column reference. Each non-null value produces an equality placeholder, an
	 * {@link Iterable} value an {@code IN} list of placeholders; null produces
	 * {@code IS NULL}, except {@link SpaceForNull} properties produce an equality
	 * comparison to a single space.
	 * </p>
	 *
	 * <p>
	 * <strong>Security note:</strong> neither a key nor a value is ever emitted
	 * as SQL text. A key that names no mapping is rejected rather than used as an
	 * identifier, so a map built from untrusted input, e.g. request parameters, can
	 * select only by mapped columns and cannot alter the statement. Values are
	 * always bound through {@link #getBeanKeyArgs(Class, Map)}.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param properties  property or column values in criterion order
	 * @return one key criterion fragment for every map entry
	 * @throws IllegalArgumentException if a key names no mapped property or column;
	 *                                  thrown when the result is iterated
	 */
	Iterable<String> getBeanKeyCriteria(Class<?> entityClass, Map<String, ?> properties);

	/**
	 * Gets arguments for the key criteria built by
	 * {@link #getBeanKeyCriteria(Class, Map)}.
	 *
	 * <p>
	 * Returns every non-null map value in map iteration order, matching the
	 * placeholders emitted by {@link #getBeanKeyCriteria(Class, Map)}. Properties
	 * are not restricted to those annotated with {@code @Id}.
	 * </p>
	 *
	 * <p>
	 * Each value is prepared for binding the same way its column's own value is by
	 * {@link #getForSql(Object, String)}. Keys are resolved as
	 * {@link #getBeanKeyCriteria(Class, Map)} resolves them.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param properties  property or column values in criterion order
	 * @return non-null bind arguments in map iteration order
	 * @throws IllegalArgumentException if a key names no mapped property or column
	 */
	Iterable<?> getBeanKeyArgs(Class<?> entityClass, Map<String, ?> properties);

	/**
	 * Gets updateable properties for an entity, treating all primary-table non-id
	 * columns as changed.
	 *
	 * @param entity entity
	 * @return changed properties
	 */
	Iterable<String> getUpdateProperties(Object entity);

	/**
	 * Gets updateable properties that differ from an original entity.
	 *
	 * @param entity   updated entity
	 * @param original original entity
	 * @return changed properties
	 */
	Iterable<String> getUpdateProperties(Object entity, Object original);

	/**
	 * Gets updateable properties that differ from a lazily supplied original
	 * entity.
	 *
	 * @param entity  updated entity
	 * @param passive original entity supplier
	 * @return changed properties
	 */
	Iterable<String> getUpdateProperties(Object entity, Supplier<Object> passive);

	/**
	 * Gets bind arguments for an update statement.
	 *
	 * @param entity     entity
	 * @param properties properties being updated
	 * @return update arguments
	 */
	Iterable<?> getUpdateArguments(Object entity, Iterable<String> properties);

	/**
	 * Builds the statement that applies a change to the supplied properties.
	 *
	 * <p>
	 * An ordinary entity yields an {@code UPDATE}. An {@link EffectiveDated} entity
	 * yields an {@code INSERT INTO … SELECT} that supersedes its current row with a
	 * new one instead, since its rows are history and are never modified in place.
	 * Both forms take the same arguments from
	 * {@link #getUpdateArguments(Object, Iterable)}.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param properties  properties being updated
	 * @return update statement, or superseding insert statement for an
	 *         {@link EffectiveDated} entity
	 */
	String getUpdateStatement(Class<?> entityClass, Iterable<String> properties);

	/**
	 * Gets delete arguments for an entity.
	 *
	 * @param entity entity
	 * @return delete arguments
	 */
	Iterable<?> getDeleteArguments(Object entity);

	/**
	 * Builds a delete statement for an entity.
	 *
	 * @param entityClass entity class
	 * @return delete statement
	 */
	String getDeleteStatement(Class<?> entityClass);

	/**
	 * Builds an insert statement for an entity.
	 *
	 * @param entityClass entity class
	 * @return insert statement
	 */
	String getInsertStatement(Class<?> entityClass);

	/**
	 * Gets insert arguments for an entity.
	 *
	 * @param entity entity
	 * @return insert arguments
	 */
	Iterable<?> getInsertArguments(Object entity);

	/**
	 * Gets a property value prepared for SQL binding.
	 *
	 * <p>
	 * A value is converted to the type the column's
	 * {@link jakarta.persistence.Column#columnDefinition() column definition}
	 * declares, where the declared type calls for it: a {@link Boolean} bound to a
	 * character column becomes {@code "Y"} or {@code "N"}, and a
	 * {@link java.util.Date} bound to a timestamp column becomes a
	 * {@link java.sql.Timestamp}. A {@link java.net.URI} is bound as its textual
	 * form. A column left to its natural type is otherwise bound unchanged.
	 * Independently of the declared type, an
	 * {@link java.time.Instant} is always bound as a {@link java.sql.Timestamp}, and
	 * a {@code null} becomes a single space for a {@link SpaceForNull} column.
	 * </p>
	 *
	 * @param entity       entity
	 * @param propertyName property name
	 * @return value prepared for SQL binding
	 */
	Object getForSql(Object entity, String propertyName);

	/**
	 * Gets a SQL literal for a value.
	 *
	 * <p>
	 * <strong>Security note:</strong> The returned literal is constructed by
	 * escaping single quotes. This method is intended for application-controlled
	 * entity values only. Never pass raw user input as the value parameter. For
	 * user-controlled criteria, use parameterized queries via
	 * {@link #getBeanKeyCriteria(Class, Map)} and
	 * {@link #getBeanKeyArgs(Class, Map)} instead, which bind every value and
	 * accept only mapped property or column names as keys; user input may supply
	 * the values of such a map, but only an allow-listed set of names should
	 * supply its keys.
	 * </p>
	 * 
	 * @param o value
	 * @return SQL literal
	 */
	String getLiteral(Object o);

	/**
	 * Maps values to SQL literals.
	 *
	 * @param o values
	 * @return SQL literals
	 */
	Iterable<String> getLiterals(Iterable<Object> o);

	/**
	 * Builds a where clause from criteria.
	 *
	 * @param whereClause criteria
	 * @return where clause, including the {@code WHERE} keyword when criteria are
	 *         present
	 */
	String getWhereClause(Iterable<String> whereClause);

	/**
	 * Builds an {@code IN} criterion.
	 *
	 * <p>
	 * <strong>Security:</strong> {@code matchCriteria} values are embedded verbatim
	 * in the generated SQL. Callers MUST ensure each value is either a
	 * bind-parameter placeholder ({@code "?"}) or the output of
	 * {@link #getLiteral(Object)}. Passing unsanitized user input produces a SQL
	 * injection vulnerability.
	 * </p>
	 * 
	 * @param leftHandSide column or expression
	 * @param matchCriteria literals or parameter placeholders
	 * @return criterion
	 */
	String getInCriteria(String leftHandSide, Iterable<String> matchCriteria);

	/**
	 * Builds a multi-column, multi-row equality criterion.
	 *
	 * <p>
	 * {@code matchCriteria} is <em>column-major</em>: each entry corresponds to one
	 * column in {@code leftHandSide} (in the same order) and provides that column's
	 * literal or placeholder value for each matching row. All inner iterables must
	 * be non-empty and the same length.
	 * </p>
	 *
	 * <p>
	 * Example — {@code leftHandSide=["COL1","COL2"]},
	 * {@code matchCriteria=[["'A'","'B'"],["'X'","'Y'"]]} produces:
	 * </p>
	 * 
	 * <pre>
	 * ((COL1 = 'A' AND COL2 = 'X')
	 *     OR (COL1 = 'B' AND COL2 = 'Y'))
	 * </pre>
	 *
	 * <p>
	 * <strong>Security:</strong> every value in {@code matchCriteria} is embedded
	 * verbatim in the generated SQL. Callers MUST ensure each value is either a
	 * bind-parameter placeholder ({@code "?"}) or the output of
	 * {@link #getLiteral(Object)}.
	 * </p>
	 *
	 * @param leftHandSide  left-hand column expressions
	 * @param matchCriteria one iterable per column (column-major), each providing
	 *                      that column's values for each matching row in order;
	 *                      each inner iterable must be non-empty
	 * @return criterion
	 * @throws IllegalArgumentException if any inner iterable in
	 *                                  {@code matchCriteria} is empty
	 */
	String getMultipartKeyListMatch(Iterable<String> leftHandSide, Iterable<Iterable<String>> matchCriteria);

	/**
	 * Builds a primary-table column match criterion.
	 *
	 * @param entityClass entity class
	 * @param col         column or property name
	 * @param matchList   literals or placeholders
	 * @return criterion
	 */
	String getColumnMatchCriteria(Class<?> entityClass, String col, Iterable<String> matchList);

	/**
	 * Builds a joined-table column match criterion.
	 *
	 * <p>
	 * When the entity declares a {@link SqlJoinType} other than
	 * {@link SqlJoinType.Type#INNER} and {@code tab} names a secondary table, the
	 * criterion also admits {@code NULL}, so that rows the outer join kept without a
	 * match survive it.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param tab         table name, qualified table name, or alias
	 * @param col         column or property name
	 * @param matchList   literals or placeholders
	 * @return criterion
	 */
	String getJoinedColumnMatchCriteria(Class<?> entityClass, String tab, String col, Iterable<String> matchList);

	/**
	 * Builds a primary-table comparison criterion.
	 *
	 * <p>
	 * <strong>Security:</strong> {@code matchList} values are embedded verbatim in
	 * the generated SQL. Callers MUST ensure each value is either a
	 * bind-parameter placeholder ({@code "?"}) or the output of
	 * {@link #getLiteral(Object)}.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param col         column or property name
	 * @param comp        comparison operator
	 * @param matchList   literals or placeholders
	 * @return criterion
	 */
	String getColumnCompareCriteria(Class<?> entityClass, String col, String comp, Iterable<String> matchList);

	/**
	 * Builds a joined-table comparison criterion.
	 *
	 * <p>
	 * When the entity declares a {@link SqlJoinType} other than
	 * {@link SqlJoinType.Type#INNER} and {@code tab} names a secondary table, the
	 * criterion also admits {@code NULL}, so that rows the outer join kept without a
	 * match survive it.
	 * </p>
	 *
	 * <p>
	 * <strong>Security:</strong> {@code matchList} values are embedded verbatim in
	 * the generated SQL. Callers MUST ensure each value is either a
	 * bind-parameter placeholder ({@code "?"}) or the output of
	 * {@link #getLiteral(Object)}.
	 * </p>
	 *
	 * @param entityClass entity class
	 * @param tab         table name, qualified table name, or alias
	 * @param col         column or property name
	 * @param comp        comparison operator
	 * @param matchList   literals or placeholders
	 * @return criterion
	 */
	String getJoinedColumnCompareCriteria(Class<?> entityClass, String tab, String col, String comp,
			Iterable<String> matchList);

	/**
	 * Builds current-row effective-date criteria using {@code CURRENT_DATE}.
	 *
	 * @param entityClass              entity class
	 * @param effectiveDatedColumnName effective-dated column
	 * @return criterion
	 */
	String getEffectiveDateCriteria(Class<?> entityClass, String effectiveDatedColumnName);

	/**
	 * Builds as-of effective-date criteria.
	 *
	 * @param entityClass              entity class
	 * @param effectiveDatedColumnName effective-dated column
	 * @param asOfDate                 SQL expression used as the as-of date
	 * @return criterion
	 */
	String getAsOfEffectiveDateCriteria(Class<?> entityClass, String effectiveDatedColumnName, String asOfDate);

	/**
	 * Builds effective-date plus sequence criteria using {@code CURRENT_DATE}.
	 *
	 * @param entityClass              entity class
	 * @param effectiveDatedColumnName effective-dated column
	 * @param seqcol                   sequence column
	 * @return criterion
	 */
	String getEffectiveDateSeqCriteria(Class<?> entityClass, String effectiveDatedColumnName, String seqcol);

	/**
	 * Builds as-of effective-date plus sequence criteria.
	 *
	 * @param entityClass              entity class
	 * @param effectiveDatedColumnName effective-dated column
	 * @param sequenceColumnName       sequence column
	 * @param asOfDate                 SQL expression used as the as-of date
	 * @return criterion
	 */
	String getAsOfEffectiveDateSeqCriteria(Class<?> entityClass, String effectiveDatedColumnName,
			String sequenceColumnName, String asOfDate);

	/**
	 * Builds max-date criteria.
	 *
	 * @param entityClass   entity class
	 * @param maxDateColumn max-date column
	 * @return criterion
	 */
	String getMaxDateCriteria(Class<?> entityClass, String maxDateColumn);

	/**
	 * Builds future effective-date criteria.
	 *
	 * @param entityClass              entity class
	 * @param effectiveDatedColumnName effective-dated column
	 * @param asOfDate                 SQL expression used as the as-of date
	 * @return criterion
	 */
	String getFutureEffectiveDateCriteria(Class<?> entityClass, String effectiveDatedColumnName, String asOfDate);

	/**
	 * Builds joined effective-date criteria using {@code CURRENT_DATE}.
	 *
	 * @param entityClass              entity class
	 * @param table                    table name, qualified table name, or alias
	 *                                 for the outer reference
	 * @param effectiveDatedColumnName effective-dated column
	 * @param idColumnNames            correlated id columns
	 * @return criterion
	 */
	String getJoinedEffectiveDateCriteria(Class<?> entityClass, String table, String effectiveDatedColumnName,
			Iterable<String> idColumnNames);

	/**
	 * Builds joined future effective-date criteria using {@code CURRENT_DATE}.
	 *
	 * @param entityClass              entity class
	 * @param table                    table name, qualified table name, or alias
	 *                                 for the outer reference
	 * @param effectiveDatedColumnName effective-dated column
	 * @param idColumnNames            correlated id columns
	 * @return criterion
	 */
	String getJoinedFutureEffectiveDateCriteria(Class<?> entityClass, String table, String effectiveDatedColumnName,
			Iterable<String> idColumnNames);

	/**
	 * Builds joined future effective-date criteria.
	 *
	 * @param entityClass              entity class
	 * @param table                    table name, qualified table name, or alias
	 *                                 for the outer reference
	 * @param effectiveDatedColumnName effective-dated column
	 * @param asOfDate                 SQL expression used as the as-of date
	 * @param idColumnNames            correlated id columns
	 * @return criterion
	 */
	String getJoinedFutureEffectiveDateCriteria(Class<?> entityClass, String table, String effectiveDatedColumnName,
			String asOfDate, Iterable<String> idColumnNames);

	/**
	 * Builds joined as-of effective-date criteria.
	 *
	 * @param entityClass              entity class
	 * @param table                    table name, qualified table name, or alias
	 *                                 for the outer reference
	 * @param effectiveDatedColumnName effective-dated column
	 * @param asOfDate                 SQL expression used as the as-of date
	 * @param idColumnNames            correlated id columns
	 * @return criterion
	 */
	String getJoinedAsOfEffectiveDateCriteria(Class<?> entityClass, String table, String effectiveDatedColumnName,
			String asOfDate, Iterable<String> idColumnNames);

	/**
	 * Builds joined as-of effective-date plus sequence criteria.
	 *
	 * @param entityClass              entity class
	 * @param table                    table name, qualified table name, or alias
	 *                                 for the outer reference
	 * @param effectiveDatedColumnName effective-dated column
	 * @param seqcol                   sequence column
	 * @param asOfDate                 SQL expression used as the as-of date
	 * @param idColumnNames            correlated id columns
	 * @return criterion
	 */
	String getJoinedAsOfEffectiveDateSeqCriteria(Class<?> entityClass, String table, String effectiveDatedColumnName,
			String seqcol, String asOfDate, Iterable<String> idColumnNames);

	/**
	 * Builds a select-for-update query from explicit where clauses.
	 *
	 * @param entityClass  entity class
	 * @param whereClauses where clauses
	 * @return select-for-update query
	 */
	String buildForUpdateCursorQueryFromBean(Class<?> entityClass, Iterable<String> whereClauses);

	/**
	 * Maps id columns to SQL-friendly Java types.
	 *
	 * @param entity entity instance or entity class
	 * @return id column type map
	 */
	Map<String, Object> mapIdColumnsToSqlTypes(Object entity);

	/**
	 * Maps columns to SQL-friendly Java types.
	 *
	 * @param entity entity instance or entity class
	 * @return column type map
	 */
	Map<String, Object> mapColumnsToSqlTypes(Object entity);

	/**
	 * Builds an {@code OR}-combined key clause for a collection of entities.
	 *
	 * <p>
	 * Null elements in {@code entities} are silently skipped. Returns {@code null}
	 * when the effective entity list is empty or when the entity class has no
	 * {@code @Id} columns.
	 * </p>
	 *
	 * <p>
	 * <strong>Security note:</strong> The returned criteria includes literals
	 * constructed by escaping single quotes. This method is intended for
	 * application-controlled entity values only. Never pass raw user input as the
	 * value parameter. For user-controlled criteria, use parameterized queries via
	 * {@link #getBeanKeyCriteria(Class, Map)} and
	 * {@link #getBeanKeyArgs(Class, Map)} instead.
	 * </p>
	 * 
	 * @param entities entities; may be {@code null} or contain {@code null}
	 *                 elements
	 * @return criteria without the {@code WHERE} keyword; {@code null} if no
	 *         criteria could be derived, indicating the query would return no
	 *         results and should be skipped
	 */
	String buildWhereClause(Iterable<?> entities);

	/**
	 * Resolves a property name from a mapped column name.
	 *
	 * @param entityClass entity class
	 * @param columnName  column name
	 * @return property name, or {@code null} when the column is unmapped
	 */
	String getPropertyNameFromBean(Class<?> entityClass, String columnName);
}
