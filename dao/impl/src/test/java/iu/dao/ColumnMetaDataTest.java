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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import edu.iu.dao.SpaceForNull;
import edu.iu.dao.SqlColumn;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.SecondaryTable;
import jakarta.persistence.Table;

@SuppressWarnings("javadoc")
public class ColumnMetaDataTest {

	private enum Status {
		ACTIVE
	}

	// =======================================================================
	// Test entity classes
	// =======================================================================

	/** Entity with a mix of column annotation styles. */
	@Entity
	@Table(name = "primary_tbl", schema = "s")
	@SecondaryTable(name = "sec_tbl", pkJoinColumns = @PrimaryKeyJoinColumn(name = "SEC_ID"))
	public static class MixedEntity {
		private long id;
		private String namedCol;
		private String unnamedCol;
		private String secCol;
		private String rawExpr;
		private String spaceCol;

		// @Id + @Column with explicit name.
		@Id
		@Column(name = "ID")
		public long getId() {
			return id;
		}

		public void setId(long id) {
			this.id = id;
		}

		// @Column with explicit name on primary table.
		@Column(name = "NAMED_COL")
		public String getNamedCol() {
			return namedCol;
		}

		public void setNamedCol(String namedCol) {
			this.namedCol = namedCol;
		}

		// @Column without a name — derives from camelToSnakeUpper("unnamedCol").
		@Column
		public String getUnnamedCol() {
			return unnamedCol;
		}

		public void setUnnamedCol(String unnamedCol) {
			this.unnamedCol = unnamedCol;
		}

		// @Column mapped to the secondary table.
		@Column(name = "SEC_COL", table = "sec_tbl")
		public String getSecCol() {
			return secCol;
		}

		public void setSecCol(String secCol) {
			this.secCol = secCol;
		}

		// @SqlColumn with a raw SQL expression.
		@SqlColumn("UPPER(named_col)")
		public String getRawExpr() {
			return rawExpr;
		}

		public void setRawExpr(String rawExpr) {
			this.rawExpr = rawExpr;
		}

		// @Column with method-level @SpaceForNull.
		@SpaceForNull
		@Column(name = "SPACE_COL")
		public String getSpaceCol() {
			return spaceCol;
		}

		public void setSpaceCol(String spaceCol) {
			this.spaceCol = spaceCol;
		}
	}

	/** Entity with class-level @SpaceForNull so all columns inherit the flag. */
	@Entity
	@SpaceForNull
	@Table(name = "spacey_tbl")
	public static class ClassSpaceForNullEntity {
		private String val;

		@Column(name = "VAL")
		public String getVal() {
			return val;
		}

		public void setVal(String val) {
			this.val = val;
		}
	}

	/** Entity whose field and getter deliberately carry conflicting mappings. */
	@Entity
	@Table(name = "conflicting")
	public static class ConflictingMappingEntity {
		@SqlColumn("FIELD_SQL")
		private String fieldSqlGetterColumn;

		@Column(name = "GETTER_COLUMN")
		public String getFieldSqlGetterColumn() {
			return fieldSqlGetterColumn;
		}

		@SqlColumn("GETTER_SQL")
		public String getFieldColumnGetterSql() {
			return fieldColumnGetterSql;
		}

		@Column(name = "FIELD_COLUMN")
		private String fieldColumnGetterSql;
	}

	// =======================================================================
	// Helpers
	// =======================================================================

	private static ColumnMetaData col(Class<?> entityClass, String propertyName) {
		return EntityMetaData.of(entityClass).columns.get(propertyName);
	}

	// =======================================================================
	// @Column path — field values
	// =======================================================================

	@Test
	public void testColumn_propertyNameSet() {
		assertEquals("namedCol", col(MixedEntity.class, "namedCol").propertyName);
	}

	@Test
	public void testColumn_columnNameFromAnnotation() {
		assertEquals("NAMED_COL", col(MixedEntity.class, "namedCol").columnName);
	}

	@Test
	public void testColumn_columnNameDerivedFromPropertyWhenAnnotationNameBlank() {
		// @Column without name → camelToSnakeUpper("unnamedCol") = "UNNAMED_COL"
		assertEquals("UNNAMED_COL", col(MixedEntity.class, "unnamedCol").columnName);
	}

	@Test
	public void testColumn_sqlEqualsColumnName() {
		final var col = col(MixedEntity.class, "namedCol");
		assertEquals(col.columnName, col.sql);
	}

	@Test
	public void testColumn_selectAliasIsNull() {
		assertNull(col(MixedEntity.class, "namedCol").selectAlias);
	}

	@Test
	public void testColumn_columnAnnotationCaptured() {
		assertNotNull(col(MixedEntity.class, "namedCol").column);
	}

	@Test
	public void testColumn_sqlColumnIsNull() {
		assertNull(col(MixedEntity.class, "namedCol").sqlColumn);
	}

	@Test
	public void testColumn_tableIsPrimaryTableWhenNoTableAttribute() {
		final var meta = EntityMetaData.of(MixedEntity.class);
		assertSame(meta.primaryTable, col(MixedEntity.class, "namedCol").table);
	}

	@Test
	public void testColumn_tableIsSecondaryTableWhenTableAttributeSet() {
		final var meta = EntityMetaData.of(MixedEntity.class);
		final var secTable = meta.secondaryTables.iterator().next();
		assertSame(secTable, col(MixedEntity.class, "secCol").table);
	}

	// =======================================================================
	// @Column path — @Id
	// =======================================================================

	@Test
	public void testColumn_idAnnotationCapturedForIdProperty() {
		assertNotNull(col(MixedEntity.class, "id").id);
	}

	@Test
	public void testColumn_idAnnotationNullForNonIdProperty() {
		assertNull(col(MixedEntity.class, "namedCol").id);
	}

	// =======================================================================
	// @Column path — spaceForNull
	// =======================================================================

	@Test
	public void testColumn_spaceForNullFalseByDefault() {
		assertFalse(col(MixedEntity.class, "namedCol").spaceForNull);
	}

	@Test
	public void testColumn_spaceForNullTrueFromMethodAnnotation() {
		assertTrue(col(MixedEntity.class, "spaceCol").spaceForNull);
	}

	@Test
	public void testColumn_spaceForNullTrueInheritedFromEntityAnnotation() {
		assertTrue(col(ClassSpaceForNullEntity.class, "val").spaceForNull);
	}

	// =======================================================================
	// @Column path — isMappedColumn / isPrimaryColumn
	// =======================================================================

	@Test
	public void testColumn_isMappedColumnTrue() {
		assertTrue(col(MixedEntity.class, "namedCol").isMappedColumn());
	}

	@Test
	public void testColumn_isPrimaryColumnTrueForPrimaryTableColumn() {
		assertTrue(col(MixedEntity.class, "namedCol").isPrimaryColumn());
	}

	@Test
	public void testColumn_isPrimaryColumnFalseForSecondaryTableColumn() {
		assertFalse(col(MixedEntity.class, "secCol").isPrimaryColumn());
	}

	// =======================================================================
	// @Column path — reference()
	// =======================================================================

	@Test
	public void testColumn_referenceUsesTableAlias() {
		assertEquals("a.NAMED_COL", col(MixedEntity.class, "namedCol").reference());
	}

	@Test
	public void testColumn_referenceWithOverrideUsesProvidedAlias() {
		assertEquals("x.NAMED_COL", col(MixedEntity.class, "namedCol").reference("x"));
	}

	@Test
	public void testColumn_referenceNullOverrideFallsBackToTableAlias() {
		assertEquals("a.NAMED_COL", col(MixedEntity.class, "namedCol").reference(null));
	}

	@Test
	public void testColumn_referenceForSecondaryColumn() {
		assertEquals("b.SEC_COL", col(MixedEntity.class, "secCol").reference());
	}

	// =======================================================================
	// @SqlColumn path — field values
	// =======================================================================

	@Test
	public void testSqlColumn_propertyNameSet() {
		assertEquals("rawExpr", col(MixedEntity.class, "rawExpr").propertyName);
	}

	@Test
	public void testSqlColumn_columnNameIsNull() {
		assertNull(col(MixedEntity.class, "rawExpr").columnName);
	}

	@Test
	public void testSqlColumn_sqlHoldsRawExpression() {
		assertEquals("UPPER(named_col)", col(MixedEntity.class, "rawExpr").sql);
	}

	@Test
	public void testSqlColumn_selectAliasIsCamelToSnakeUpperOfPropertyName() {
		// camelToSnakeUpper("rawExpr") = "RAW_EXPR"
		assertEquals("RAW_EXPR", col(MixedEntity.class, "rawExpr").selectAlias);
	}

	@Test
	public void testSqlColumn_tableIsNull() {
		assertNull(col(MixedEntity.class, "rawExpr").table);
	}

	@Test
	public void testSqlColumn_columnAnnotationIsNull() {
		assertNull(col(MixedEntity.class, "rawExpr").column);
	}

	@Test
	public void testSqlColumn_sqlColumnAnnotationCaptured() {
		assertNotNull(col(MixedEntity.class, "rawExpr").sqlColumn);
		assertEquals("UPPER(named_col)", col(MixedEntity.class, "rawExpr").sqlColumn.value());
	}

	// =======================================================================
	// @SqlColumn path — isMappedColumn / isPrimaryColumn
	// =======================================================================

	@Test
	public void testSqlColumn_isMappedColumnFalse() {
		assertFalse(col(MixedEntity.class, "rawExpr").isMappedColumn());
	}

	@Test
	public void testSqlColumn_isPrimaryColumnFalse() {
		assertFalse(col(MixedEntity.class, "rawExpr").isPrimaryColumn());
	}

	// =======================================================================
	// @SqlColumn path — reference()
	// =======================================================================

	@Test
	public void testSqlColumn_referenceReturnsRawExpressionWithNoAlias() {
		assertEquals("UPPER(named_col)", col(MixedEntity.class, "rawExpr").reference());
	}

	@Test
	public void testSqlColumn_referenceWithOverrideStillReturnsRawExpressionWithNoAlias() {
		// aliasOverride is ignored when table is null
		assertEquals("UPPER(named_col)", col(MixedEntity.class, "rawExpr").reference("x"));
	}

	@Test
	public void testFieldSqlColumnWinsOverGetterColumn() {
		final var column = col(ConflictingMappingEntity.class, "fieldSqlGetterColumn");
		assertEquals("FIELD_SQL", column.sql);
		assertNull(column.column);
		assertNotNull(column.sqlColumn);
	}

	@Test
	public void testFieldColumnWinsOverGetterSqlColumn() {
		final var column = col(ConflictingMappingEntity.class, "fieldColumnGetterSql");
		assertEquals("FIELD_COLUMN", column.columnName);
		assertNotNull(column.column);
		assertNull(column.sqlColumn);
	}

	// =======================================================================
	// property field
	// =======================================================================

	@Test
	public void testProperty_descriptorIsSet() {
		final var col = col(MixedEntity.class, "namedCol");
		assertNotNull(col.property);
		assertEquals("namedCol", col.property.getName());
	}

	// =======================================================================
	// normalizeArgument
	// =======================================================================

	/** Columns whose declared SQL type calls for a coerced bind value. */
	@Entity
	@Table(name = "coerced", schema = "s")
	public static class CoercedEntity {
		@Id
		@Column(name = "ID")
		private long id;

		/** Flag stored as a character column. */
		@Column(name = "ACTIVE", columnDefinition = "CHAR(1)")
		private boolean active;

		/** Character column holding something other than a flag. */
		@Column(name = "LABEL", columnDefinition = "VARCHAR(32)")
		private String label;

		/** Timestamp column reached through the generic date type. */
		@Column(name = "CREATED", columnDefinition = "TIMESTAMP")
		private java.util.Date created;

		/** Flag left to its natural boolean type. */
		@Column(name = "ENABLED")
		private boolean enabled;

		/** Flag stored as a character column, declared as the boxed type. */
		@Column(name = "FLAGGED", columnDefinition = "CHAR(1)")
		private Boolean flagged;

		/** Enum stored using its declared constant name. */
		@Column(name = "STATUS", columnDefinition = "VARCHAR(16)")
		private Status status;

		/** URI stored as text. */
		@Column(name = "LINK", columnDefinition = "VARCHAR(256)")
		private URI link;
	}

	/** Duration columns stored as ISO-8601 text or numeric seconds. */
	@Entity
	@Table(name = "durations", schema = "s")
	public static class DurationEntity {
		@Id
		@Column(name = "ID")
		private long id;

		@Column(name = "DEFAULT_VALUE")
		private Duration defaultValue;

		@Column(name = "CHAR_VALUE", columnDefinition = "CHAR(30)")
		private Duration charValue;

		@Column(name = "NUMBER_VALUE", columnDefinition = "NUMBER(10)")
		private Duration numberValue;

		@Column(name = "INTEGER_VALUE", columnDefinition = "INTEGER")
		private Duration integerValue;

		@Column(name = "TIMESTAMP_VALUE", columnDefinition = "TIMESTAMP")
		private Duration timestampValue;
	}

	@Test
	public void testNormalizeArgument_booleanForCharacterColumn_becomesYOrN() {
		final var active = col(CoercedEntity.class, "active");
		assertEquals("Y", active.normalizeArgument(Boolean.TRUE));
		assertEquals("N", active.normalizeArgument(Boolean.FALSE));
	}

	@Test
	public void testNormalizeArgument_booleanForBooleanColumn_isUnchanged() {
		// Only a column declared as character text stores a flag as Y/N.
		assertSame(Boolean.TRUE, col(CoercedEntity.class, "enabled").normalizeArgument(Boolean.TRUE));
	}

	@Test
	public void testNormalizeArgument_nonBooleanForCharacterColumn_isUnchanged() {
		final var value = "already text";
		assertSame(value, col(CoercedEntity.class, "label").normalizeArgument(value));
	}

	@Test
	public void testNormalizeArgument_enumForCharacterColumn_becomesConstantName() {
		assertEquals("ACTIVE", col(CoercedEntity.class, "status").normalizeArgument(Status.ACTIVE));
	}

	@Test
	public void testNormalizeArgument_uri_becomesText() {
		final var uri = URI.create("https://example.iu.edu/records/42?include=details");
		assertEquals(uri.toString(), col(CoercedEntity.class, "link").normalizeArgument(uri));
	}

	@Test
	public void testNormalizeArgument_dateForTimestampColumn_becomesTimestamp() {
		final var created = col(CoercedEntity.class, "created");
		final var value = new java.util.Date(1234L);
		final var result = created.normalizeArgument(value);
		assertInstanceOf(Timestamp.class, result);
		assertEquals(new Timestamp(1234L), result);
	}

	@Test
	public void testNormalizeArgument_timestampForTimestampColumn_isUnchanged() {
		// A Timestamp is itself a java.util.Date, and needs no second conversion.
		final var value = new Timestamp(1234L);
		assertSame(value, col(CoercedEntity.class, "created").normalizeArgument(value));
	}

	@Test
	public void testNormalizeArgument_nonDateForTimestampColumn_isUnchanged() {
		final var value = "not a date";
		assertSame(value, col(CoercedEntity.class, "created").normalizeArgument(value));
	}

	@Test
	public void testNormalizeArgument_dateForNonTimestampColumn_isUnchanged() {
		final var value = new java.util.Date(1234L);
		assertSame(value, col(CoercedEntity.class, "label").normalizeArgument(value));
	}

	@Test
	public void testNormalizeArgument_durationUsesIsoTextOrNumericSeconds() {
		final var duration = Duration.ofMinutes(5).plusMillis(123L);
		assertEquals("PT5M0.123S", col(DurationEntity.class, "defaultValue").normalizeArgument(duration));
		assertEquals("PT5M0.123S", col(DurationEntity.class, "charValue").normalizeArgument(duration));
		assertEquals(300L, col(DurationEntity.class, "numberValue").normalizeArgument(duration));
		assertEquals(300L, col(DurationEntity.class, "integerValue").normalizeArgument(duration));
		// An unsupported storage definition leaves the value for the driver to handle.
		assertSame(duration, col(DurationEntity.class, "timestampValue").normalizeArgument(duration));
	}

	// =======================================================================
	// normalizeResult
	// =======================================================================

	/** Member declared as an Instant, which no JDBC driver returns natively. */
	@Entity
	@Table(name = "coerced", schema = "s")
	public static class InstantEntity {
		@Id
		@Column(name = "ID")
		private long id;

		@Column(name = "CREATED")
		private Instant created;

		@Column(name = "LABEL")
		@SpaceForNull
		private String label;
	}

	@Test
	public void testNormalizeResult_characterFlagBecomesBoolean() {
		final var active = col(CoercedEntity.class, "active");
		assertEquals(Boolean.TRUE, active.normalizeResult("Y"));
		assertEquals(Boolean.FALSE, active.normalizeResult("N"));

		// Declared as the boxed type rather than the primitive.
		assertEquals(Boolean.TRUE, col(CoercedEntity.class, "flagged").normalizeResult("Y"));
	}

	@Test
	public void testNormalizeResult_timestampBecomesInstantForAnInstantMember() {
		final var created = col(InstantEntity.class, "created");
		final var now = Instant.ofEpochMilli(1234L);
		assertEquals(now, created.normalizeResult(Timestamp.from(now)));
	}

	@Test
	public void testNormalizeResult_durationParsesIsoTextAndNumericSeconds() {
		final var expected = Duration.ofMinutes(5).plusMillis(123L);
		assertEquals(expected, col(DurationEntity.class, "defaultValue").normalizeResult("PT5M0.123S"));
		assertEquals(expected, col(DurationEntity.class, "charValue").normalizeResult("PT5M0.123S"));
		assertEquals(Duration.ofSeconds(300L), col(DurationEntity.class, "numberValue").normalizeResult(
				new java.math.BigDecimal("300")));
		assertEquals(Duration.ofSeconds(300L), col(DurationEntity.class, "integerValue").normalizeResult(300L));
		final var timestamp = new Timestamp(1234L);
		assertSame(timestamp, col(DurationEntity.class, "timestampValue").normalizeResult(timestamp));
	}

	@Test
	public void testNormalizeResult_uriText_becomesUri() {
		final var uri = URI.create("https://example.iu.edu/records/42?include=details");
		assertEquals(uri, col(CoercedEntity.class, "link").normalizeResult(uri.toString()));
	}

	@Test
	public void testNormalizeResult_singleSpaceBecomesNullForASpaceForNullColumn() {
		assertNull(col(InstantEntity.class, "label").normalizeResult(" "));
		// Only the single space, and only where the column asked for it.
		assertEquals("text", col(InstantEntity.class, "label").normalizeResult("text"));
		assertEquals(" ", col(CoercedEntity.class, "label").normalizeResult(" "));
	}

	@Test
	public void testNormalizeResult_charPaddingIsStrippedBeforeParsing() {
		// a fixed-width CHAR(n) column pads what it stores with trailing blanks
		final var uri = URI.create("https://example.iu.edu/a");
		assertEquals(uri, col(CoercedEntity.class, "link").normalizeResult(uri + "   "));
		assertEquals(Duration.ofMinutes(5L), col(DurationEntity.class, "charValue").normalizeResult("PT5M   "));
		assertEquals(Boolean.TRUE, col(CoercedEntity.class, "active").normalizeResult("Y  "));
		// text read into a String member is left as the database answered it
		assertEquals("text  ", col(CoercedEntity.class, "label").normalizeResult("text  "));
		// and the same for the conversions coerce performs
		assertEquals(Status.ACTIVE, col(CoercedEntity.class, "status").normalizeResult("ACTIVE  "));
		assertEquals(Status.ACTIVE, DaoUtils.coerce(Status.class, "ACTIVE  "));
		assertEquals(Boolean.TRUE, DaoUtils.coerce(Boolean.class, "true  "));
	}

	@Test
	public void testNormalizeResult_paddedSpaceBecomesNullForASpaceForNullColumn() {
		// CHAR(n) reads the single space it stored back as n blanks
		assertNull(col(InstantEntity.class, "label").normalizeResult("    "));
		assertNull(col(InstantEntity.class, "label").normalizeResult(""));
		// a value that is not text is never the space standing in for null
		assertEquals(1234L, col(InstantEntity.class, "label").normalizeResult(1234L));
	}

	@Test
	public void testNormalizeResult_valueAlreadyOfTheMembersType_isUnchanged() {
		final var value = "already text";
		assertSame(value, col(CoercedEntity.class, "label").normalizeResult(value));
	}

	@Test
	public void testNormalizeResult_nullAndUnconvertibleValues_areUnchanged() {
		assertNull(col(CoercedEntity.class, "label").normalizeResult(null));
		// An Instant member handed something that is not a Timestamp, and a boolean
		// member, URI member, and boolean member handed incompatible values are all
		// left alone.
		assertEquals(1234L, col(InstantEntity.class, "created").normalizeResult(1234L));
		assertEquals(1234L, col(CoercedEntity.class, "link").normalizeResult(1234L));
		assertEquals(1234L, col(CoercedEntity.class, "active").normalizeResult(1234L));
	}

	@Test
	public void testNormalizeArgumentAndResult_roundTripEachOther() {
		final var active = col(CoercedEntity.class, "active");
		assertEquals(Boolean.TRUE, active.normalizeResult(active.normalizeArgument(true)));
		assertEquals(Boolean.FALSE, active.normalizeResult(active.normalizeArgument(false)));

		final var created = col(InstantEntity.class, "created");
		final var now = Instant.ofEpochMilli(1234L);
		assertEquals(now, created.normalizeResult(created.normalizeArgument(now)));

		final var label = col(InstantEntity.class, "label");
		assertNull(label.normalizeResult(label.normalizeArgument(null)));
	}

	@Test
	public void testNormalizeArgument_nullWithSpaceForNullFalse_returnsNull() {
		assertNull(col(MixedEntity.class, "namedCol").normalizeArgument(null));
	}

	@Test
	public void testNormalizeArgument_nullWithSpaceForNullTrue_returnsSpace() {
		assertEquals(" ", col(MixedEntity.class, "spaceCol").normalizeArgument(null));
	}

	@Test
	public void testNormalizeArgument_instantValue_returnsTimestamp() {
		final var now = Instant.now();
		final var result = col(MixedEntity.class, "namedCol").normalizeArgument(now);
		assertInstanceOf(Timestamp.class, result);
		assertEquals(Timestamp.from(now), result);
	}

	@Test
	public void testNormalizeArgument_nonNullNonInstant_returnsSameInstance() {
		final var value = "hello";
		assertSame(value, col(MixedEntity.class, "namedCol").normalizeArgument(value));
	}

	@Test
	public void testNormalizeArgument_spaceForNullTrue_nonNullValue_returnsSameInstance() {
		// spaceForNull only triggers for null; non-null values pass through unchanged
		final var value = "not-null";
		assertSame(value, col(MixedEntity.class, "spaceCol").normalizeArgument(value));
	}

	// =======================================================================
	// fieldMapped — which member the mapping was declared on
	// =======================================================================

	/**
	 * Entity whose stored values are its fields, reached through accessors that
	 * convert to a type the database knows nothing about.
	 */
	@Entity
	@Table(name = "converting_tbl")
	public static class ConvertingEntity {
		@Id
		@Column(name = "ID")
		private long id;

		/** Stored as delimited text; exposed as the list the application works with. */
		@Column(name = "TAGS")
		private String tags;

		/** Same arrangement for a raw SQL expression rather than a column. */
		@SqlColumn("UPPER(tags)")
		private String upperTags;

		/** Mapped on the getter, so the property remains authoritative. */
		private String label;

		public List<String> getTags() {
			return tags == null ? List.of() : List.of(tags.split(","));
		}

		public void setTags(List<String> tags) {
			this.tags = String.join(",", tags);
		}

		public List<String> getUpperTags() {
			return upperTags == null ? List.of() : List.of(upperTags.split(","));
		}

		public void setUpperTags(List<String> upperTags) {
			this.upperTags = String.join(",", upperTags);
		}

		@Column(name = "LABEL")
		public String getLabel() {
			return label;
		}

		public void setLabel(String label) {
			this.label = label;
		}
	}

	@Test
	public void testFieldMapped_trueWhenTheAnnotationIsOnTheField() {
		assertTrue(col(ConvertingEntity.class, "tags").fieldMapped);
		assertTrue(col(ConvertingEntity.class, "upperTags").fieldMapped);
		// A column mapped on a field with no bean property at all.
		assertTrue(col(ConvertingEntity.class, "id").fieldMapped);
	}

	@Test
	public void testFieldMapped_falseWhenTheAnnotationIsOnTheGetter() {
		assertFalse(col(ConvertingEntity.class, "label").fieldMapped);
		assertFalse(col(MixedEntity.class, "namedCol").fieldMapped);
		assertFalse(col(MixedEntity.class, "rawExpr").fieldMapped);
	}

	@Test
	public void testFieldMapped_javaTypeAndSqlTypeDescribeTheFieldNotTheProperty() {
		// The property converts, so only the field's type is the one the column holds.
		final var tags = col(ConvertingEntity.class, "tags");
		assertEquals(String.class, tags.javaType);
		assertEquals(String.class, tags.sqlType);

		assertEquals(String.class, col(ConvertingEntity.class, "upperTags").javaType);
	}

	@Test
	public void testFieldMapped_javaTypeStillDescribesThePropertyWhenTheGetterIsAnnotated() {
		assertEquals(String.class, col(ConvertingEntity.class, "label").javaType);
	}

	@Test
	public void testFieldMapped_valuesAreReadFromTheFieldAndNotThroughTheGetter() {
		final var entity = new ConvertingEntity();
		entity.setTags(List.of("a", "b"));
		entity.setUpperTags(List.of("c", "d"));
		entity.setLabel("seed");

		// The getter would have answered with a List; the stored text is what binds.
		assertEquals("a,b", DaoUtils.getPropertyValue(entity, col(ConvertingEntity.class, "tags")));
		assertEquals("c,d", DaoUtils.getPropertyValue(entity, col(ConvertingEntity.class, "upperTags")));

		// A getter-mapped property is still read through its getter.
		assertEquals("seed", DaoUtils.getPropertyValue(entity, col(ConvertingEntity.class, "label")));
	}

	@Test
	public void testFieldMapped_valuesReadFromTheDatabaseAreConvertedForTheField() {
		// Coercion targets the field's type, so text read from a text column arrives
		// unchanged rather than being aimed at the property's List.
		final var tags = col(ConvertingEntity.class, "tags");
		final var value = "a,b";
		assertSame(value, tags.normalizeResult(value));
	}

	/** Column annotated on both the field and the getter. */
	@Entity
	@Table(name = "both_tbl")
	public static class BothAnnotatedEntity {
		@Id
		@Column(name = "ID")
		private long id;

		@Column(name = "FROM_FIELD", columnDefinition = "VARCHAR(8)")
		@SpaceForNull
		private String val;

		@Column(name = "FROM_GETTER")
		public String getVal() {
			return val;
		}

		public void setVal(String val) {
			this.val = val;
		}
	}

	@Test
	public void testFieldMapped_fieldAnnotationWinsWhenBothMembersAreAnnotated() {
		// The column is stored in the field, so the field's annotation is the one
		// describing it — naming the column from the getter while reading the field
		// would describe two different values.
		final var val = col(BothAnnotatedEntity.class, "val");
		assertTrue(val.fieldMapped);
		assertEquals("FROM_FIELD", val.columnName);
		assertEquals("VARCHAR(8)", val.column.columnDefinition());
	}

	@Test
	public void testFieldMapped_markerAnnotationsAreAcceptedOnEitherMember() {
		// @Id and @SpaceForNull say nothing about type or naming, so either member
		// carrying one is enough.
		assertNotNull(col(ConvertingEntity.class, "id").id);
		assertTrue(col(BothAnnotatedEntity.class, "val").spaceForNull);
		assertTrue(col(MixedEntity.class, "spaceCol").spaceForNull);
	}

}
