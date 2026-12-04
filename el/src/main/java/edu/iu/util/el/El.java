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
package edu.iu.util.el;

import static edu.iu.util.el.ElUtils.ANY;
import static edu.iu.util.el.ElUtils.EMPTY;
import static edu.iu.util.el.ElUtils.ESC_TOKEN;
import static edu.iu.util.el.ElUtils.getCloseBracket;
import static edu.iu.util.el.ElUtils.getIndexFrom;
import static edu.iu.util.el.ElUtils.getMatchOperandEnd;
import static edu.iu.util.el.ElUtils.isLiteral;
import static edu.iu.util.el.ElUtils.literal;
import static edu.iu.util.el.ElUtils.select;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import edu.iu.IuCacheMap;
import edu.iu.client.IuJson;
import edu.iu.client.IuJsonAdapter;
import jakarta.json.Json;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;

/**
 * Evaluates a compact expression and template language over Jakarta JSON
 * values. It is intended for thin views whose templates are stored as module or
 * class-path resources.
 *
 * <p>
 * Expressions start with a context symbol and may be followed by path elements
 * and postfix operations. Supported expression features include:
 * </p>
 * <ul>
 * <li>{@code $} selects the current JSON context, {@code root} selects the
 * original context, {@code _} selects the previous expression result, and
 * {@code p.} evaluates a path against the parent template context.</li>
 * <li>{@code i}, {@code head}, and {@code tail} expose an array item's index,
 * whether it is the first item, and whether it is not the first item while a
 * template is iterating an array or, when introspecting an object with
 * {@code &}, a property's name in place of a numeric index.</li>
 * <li>Dot-separated path elements select object members or array indexes. A
 * path element beginning with {@code /} is evaluated as a JSON Pointer; for
 * example, {@code $./items/0/name}. Selecting through a missing or JSON null
 * value yields a missing value rather than failing, so a path may be applied to
 * an optional value without guarding it; only a path applied to a non-null
 * scalar fails. If a selection fails, its exception includes a suppressed
 * diagnostic positioned at the operation that follows the failed path
 * element.</li>
 * <li>{@code '} quotes the rest of an expression as text, {@code *} starts a
 * comment, and {@code @} returns raw text. Atomic results are HTML-escaped by
 * default.</li>
 * <li>{@code ?} evaluates its following expression when the current value is
 * truthy, and {@code !} evaluates its following expression when the value is
 * falsey. The two may be combined as {@code condition?ifTrue!ifFalse}. Missing
 * values, JSON null, false, and numbers whose integer value is zero are
 * falsey.</li>
 * <li>{@code =} compares the current value with the operand that follows, up to
 * the first {@code ?} or {@code !} so that a match may be followed by a
 * conditional. An operand beginning with {@code $}, {@code _}, or a control
 * character is evaluated as an expression; any other operand is literal text,
 * read as a JSON number when it is numeric and as a JSON string otherwise.
 * Numbers compare by {@link java.math.BigDecimal} value, so {@code 3.140} does
 * not match {@code 3.14}.</li>
 * <li>{@code #} formats a number with a {@link DecimalFormat} pattern and an
 * ISO 8601 date or date/time string with a {@link SimpleDateFormat} pattern. An
 * invalid pattern throws {@link IllegalArgumentException}; text that cannot be
 * read as a date is left unformatted and reported at {@link Level#FINE}.</li>
 * <li>{@code &} marks the current value, which must be a JSON object, so that
 * the template applied by the expression that follows (see {@code <} below) is
 * applied once per property instead of once for the whole object. {@code &}
 * applied to a value that is not a JSON object throws
 * {@link IllegalArgumentException}.</li>
 * </ul>
 *
 * <p>
 * {@code <} applies a template whose resource path is produced by the following
 * expression. Resource paths are passed verbatim to {@code readResource}. A
 * template contains expressions in braces, such as {@code {$.name}}; prefixing
 * an opening brace with {@code \} leaves it as literal text. Applying a
 * template to an array renders it once per item, and applying a template to an
 * object marked with {@code &} renders it once per property; both make the
 * iteration symbols above available. An inline template is delimited by
 * backticks after {@code <}, for example {@code <`Hello {$.name}`}. Nested
 * resource and inline templates are supported.
 * </p>
 */
public final class El {

	private static final Logger LOG = Logger.getLogger(El.class.getName());

	private static final ThreadLocal<DecimalFormat> DECIMAL_FMT = new ThreadLocal<DecimalFormat>() {
		@Override
		protected DecimalFormat initialValue() {
			return new DecimalFormat();
		}
	};

	private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

	private static final ThreadLocal<SimpleDateFormat> DATE_FMT = new ThreadLocal<SimpleDateFormat>() {
		@Override
		protected SimpleDateFormat initialValue() {
			return new SimpleDateFormat();
		}
	};

	private static final Map<String, ElTemplate> TEMPLATE_CACHE = new IuCacheMap<>(Duration.ofMinutes(5));
	private static final Map<String, ElTemplate> INLINE_TEMPLATE_CACHE = new IuCacheMap<>(Duration.ofMinutes(5));

	private El() {
	}

	/**
	 * Evaluate an expression with no context.
	 * 
	 * @param expr input expression
	 * @return {@link JsonValue} representation of the input expression
	 */
	public static JsonValue eval(String expr) {
		return eval(null, expr);
	}

	/**
	 * Evaluate an expression within a given context.
	 * 
	 * @param context context within which to evaluate the expression
	 * @param expr    the expression to evaluate
	 * @return {@link JsonValue} representation of the input expression within the
	 *         given context
	 */
	public static JsonValue eval(JsonValue context, String expr) {
		return eval(context, expr, null);
	}

	private static boolean isTruthy(JsonValue value) {
		return value != null //
				&& !((value instanceof JsonNumber n) //
						&& n.intValue() == 0) //
				&& !JsonValue.FALSE.equals(value) //
				&& !JsonValue.NULL.equals(value);
	}

	/**
	 * Evaluate an expression within a given context.
	 * 
	 * @param context      context within which to evaluate the expression
	 * @param expr         the expression to evaluate
	 * @param readResource resource evaluation function; SHOULD map strictly to a
	 *                     least-privilege set of preloaded template resources. Note
	 *                     that this utility performs no verification of resource
	 *                     names, e.g., to prevent path traversal. The caller is
	 *                     responsible for sanitizing template names before using to
	 *                     locate a file or hosted resource.
	 * @return {@link JsonValue} representation of the input expression within the
	 *         given context
	 */
	public static JsonValue eval(JsonValue context, String expr, Function<String, String> readResource) {
		return eval(context, expr, readResource, INLINE_TEMPLATE_CACHE, TEMPLATE_CACHE);
	}

	/**
	 * Evaluate an expression within a given context.
	 * 
	 * @param context             context within which to evaluate the expression
	 * @param expr                the expression to evaluate
	 * @param readResource        resource evaluation function; SHOULD map strictly
	 *                            to a least-privilege set of preloaded template
	 *                            resources. Note that this utility performs no
	 *                            verification of resource names, e.g., to prevent
	 *                            path traversal. The caller is responsible for
	 *                            sanitizing template names before using to locate a
	 *                            file or hosted resource.
	 * @param inlineTemplateCache externally supplied map instance for caching
	 *                            parsed inline templates
	 * @param templateCache       externally supplied map instance for caching
	 *                            parsed resource-backed templates
	 * @return {@link JsonValue} representation of the input expression within the
	 *         given context
	 */
	@SuppressWarnings({ "rawtypes", "unchecked" })
	public static JsonValue eval(JsonValue context, String expr, Function<String, String> readResource,
			Map<String, ?> inlineTemplateCache, Map<String, ?> templateCache) {
		final var rootContext = new ElContext(context, expr);
		final Deque<ElContext> evalStack = new ArrayDeque<>();
		evalStack.push(rootContext);

		while (!evalStack.isEmpty()) {
			final var evalContext = evalStack.pop();
			if (evalContext.isEmpty()) {
				evalContext.complete();
				continue;
			} else
				evalStack.push(evalContext);

			final var position = evalContext.getPosition();
			final var expression = evalContext.getExpression();
			switch (expression.charAt(0)) {

			case '*': // comment
				if (position == 0)
					evalContext.setResult(EMPTY);
				evalContext.setPositionAtEnd();
				break;

			case '\'': { // quote
				if (position != 0)
					throw new IllegalArgumentException("unexpected ' " + evalContext);

				var endPos = getIndexFrom(expression, '*', 1);
				while (endPos > 0) {
					if (expression.charAt(endPos - 1) != ESC_TOKEN)
						break;

					endPos = getIndexFrom(expression, '*', endPos + 1);
				}

				final String quoted;
				if (endPos == -1)
					quoted = expression.substring(1);
				else
					quoted = expression.substring(1, endPos);

				evalContext.setResult(IuJson.string(quoted.replace("\\*", "*")));
				evalContext.setPositionAtEnd();
				break;
			}

			case '@': // raw
				if (position != 0)
					throw new IllegalArgumentException("unexpected @ " + evalContext);

				evalContext.markAsRaw();
				evalContext.trim(1);
				break;

			case '&': { // introspect
				final var result = evalContext.getResult();
				if (!(result instanceof JsonObject))
					throw new IllegalArgumentException("unexpected & " + evalContext);

				evalContext.markAsIntrospect();
				evalContext.trim(1);
				break;
			}

			case '<': { // template
				final var result = evalContext.getResult();
				final var templatePathExpr = expression.substring(1);
				evalContext.setPositionAtEnd();
				evalContext.markAsRaw();

				final var inline = templatePathExpr.startsWith("`");

				if (inline) {
					final var elen = templatePathExpr.length();
					if (elen <= 1 //
							|| templatePathExpr.charAt(elen - 1) != '`')
						throw new IllegalArgumentException("inline template doesn't end with '`'");

					ElTemplate template = (ElTemplate) inlineTemplateCache.get(templatePathExpr);
					if (template == null)
						((Map) inlineTemplateCache).put(templatePathExpr, template = new ElTemplate(
								templatePathExpr.substring(1, templatePathExpr.length() - 1)));
					template.apply(result, evalContext, evalStack);
				} else {
					final var templatePathContext = new ElContext(evalContext, result, templatePathExpr,
							templateName -> {
								if (!(templateName instanceof JsonString js))
									throw new IllegalArgumentException(
											"invalid template name " + templateName + ", expected a string");

								final var path = js.getString();

								ElTemplate template = (ElTemplate) templateCache.get(path);
								if (template == null)
									((Map) templateCache).put(path,
											template = new ElTemplate(Objects.requireNonNull(
													Objects.requireNonNull(readResource,
															"missing readResource function").apply(path),
													"missing resource content " + path)));

								template.apply(result, evalContext, evalStack);
							});
					templatePathContext.markAsRaw();

					evalStack.push(templatePathContext);
				}
				break;
			}

			case '[': {
				final var closeBracket = getCloseBracket(expression, 1);
				if (closeBracket == -1)
					throw new IllegalArgumentException("missing close bracket ']'");

				evalContext.advancePosition(closeBracket + 1);

				final var result = evalContext.getResult();
				ElContext subContext = new ElContext(evalContext, false, null, evalContext.getContext(),
						expression.substring(1, closeBracket), name -> evalContext.setResult(select(result, name)));
				subContext.markAsRaw(); // operand, not output
				evalStack.push(subContext);
				break;
			}

			case '.': {
				final var endOfReference = getIndexFrom(expression, ANY, 1);
				final JsonValue result;
				try {
					try {
						if (endOfReference == -1)
							result = select(evalContext.getResult(), expression.substring(1));
						else
							result = select(evalContext.getResult(), expression.substring(1, endOfReference));
					} finally {
						if (endOfReference == -1)
							evalContext.setPositionAtEnd();
						else
							evalContext.advancePosition(endOfReference);
					}
				} catch (RuntimeException e) {
					e.addSuppressed(new Throwable("Evaluating " + evalContext));
					throw e;
				}
				evalContext.setResult(result);
				break;
			}

			case '?': { // if conditional
				final var result = evalContext.getResult();
				final var truthy = isTruthy(result);

				final var unlessPos = getIndexFrom(expression, '!', 1);
				if (truthy) {
					final var truthyExpression = unlessPos == -1 //
							? expression.substring(1)
							: expression.substring(1, unlessPos);

					evalStack.push(new ElContext(evalContext, evalContext.getContext(), truthyExpression,
							evalContext::setCompletedResult));

					evalContext.setPositionAtEnd();
				}

				else if (unlessPos == -1)
					evalContext.setPositionAtEnd();
				else
					evalContext.advancePosition(unlessPos);

				break;
			}

			case '!': { // unless conditional
				final var result = evalContext.getResult();
				if (!isTruthy(result))
					evalStack.push(new ElContext(evalContext, evalContext.getContext(), expression.substring(1),
							evalContext::setCompletedResult));
				else
					evalContext.setResult(null);

				evalContext.setPositionAtEnd();
				break;
			}

			case '=': { // equals match
				final var operandEnd = getMatchOperandEnd(expression);
				final var operand = expression.substring(1, operandEnd);
				if (isLiteral(operand))
					evalContext.setMatchResult(literal(operand));
				else {
					final var operandContext = new ElContext(evalContext, evalContext.getContext(), operand,
							evalContext::setMatchResult);
					operandContext.markAsRaw(); // operand, not output
					evalStack.push(operandContext);
				}

				evalContext.advancePosition(operandEnd);
				break;
			}

			case '#': { // format
				final var cval = evalContext.getResult();
				if (cval instanceof JsonNumber) {
					DecimalFormat df = DECIMAL_FMT.get();
					df.applyPattern(expression.substring(1));
					evalContext.setResult(Json.createValue(df.format(((JsonNumber) cval).numberValue())));
				}

				if (cval instanceof JsonString) {
					// applied before the value is read so that an invalid pattern fails here, as
					// it does on the number branch above, instead of being absorbed as if the
					// value were at fault
					final SimpleDateFormat df = DATE_FMT.get();
					df.applyPattern(expression.substring(1));

					// a date and time renders in the default zone; a date alone is a calendar
					// day, read at midnight UTC, so it renders as that day wherever the JVM is
					df.setTimeZone(((JsonString) cval).getString().indexOf('T') == -1 ? UTC : TimeZone.getDefault());

					Date date;
					try {
						date = IuJsonAdapter.of(Date.class).fromJson(cval);
					} catch (DateTimeException e) {
						date = null;
						LOG.log(Level.FINE, e, () -> "Not a date/time value, evaluating " + evalContext);
					}

					if (date != null)
						evalContext.setResult(Json.createValue(df.format(date)));
				}

				evalContext.setPositionAtEnd();
				break;
			}

			default: {
				final var nextControlChar = getIndexFrom(expression, ANY, 0);
				final String symbol;
				if (nextControlChar == -1) {
					evalContext.setPositionAtEnd();
					symbol = expression;
				} else {
					evalContext.advancePosition(nextControlChar);
					symbol = expression.substring(0, nextControlChar);
				}

				switch (symbol) {
				case "p": {
					final var parentContext = Objects.requireNonNull(evalContext.getParent(), "missing parent context");
					evalStack.push(new ElContext(parentContext, parentContext.getContext(), expression.substring(1),
							evalContext::setCompletedResult));
					evalContext.setPositionAtEnd();
					continue;
				}

				case "_": {
					final var parentContext = Objects.requireNonNull(evalContext.getParent(), "missing parent context");
					evalStack.push(new ElContext(parentContext, parentContext.getThis(), expression.substring(1),
							evalContext::setCompletedResult));
					evalContext.setPositionAtEnd();
					continue;
				}

				case "root": {
					evalContext.setResult(evalContext.getRoot());
					continue;
				}

				case "$": {
					continue;
				}

				case "head": {
					evalContext.setResult(evalContext.isHead() ? JsonValue.TRUE : JsonValue.FALSE);
					continue;
				}

				case "tail": {
					evalContext.setResult(evalContext.isHead() ? JsonValue.FALSE : JsonValue.TRUE);
					continue;
				}

				case "i": {
					evalContext.setResult(evalContext.getIndex());
					continue;
				}

				default: {
					evalContext.setResult(select(evalContext.getResult(), symbol));
					continue;
				}
				}
			}
			}
		}

		return rootContext.getResult();
	}

}
