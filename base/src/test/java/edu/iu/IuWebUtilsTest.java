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
package edu.iu;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;

@SuppressWarnings("javadoc")
public class IuWebUtilsTest {

	@Test
	public void testIsValidResourceUri() throws URISyntaxException {
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo/bar")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo:/bar")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo:bar")));
		assertTrue(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/foo?baz")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz;/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz%3B/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz%3b/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("https://h/api/..%3B/admin")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz%2ffoo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz%2Ffoo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz%5cfoo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz%5Cfoo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2E")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2E/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2E%2E")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2E%2E/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2e")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2e/foo")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2e%2e")));
		assertFalse(IuWebUtils.isValidResourceUri(new URI("foo://bar/baz/%2e%2e/foo")));
	}

	@Test
	public void testIsRoot() throws URISyntaxException {
		assertFalse(IuWebUtils.isRootOf(new URI("bar"), new URI("bar")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo:bar"), new URI("foo:bar")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo:bar"), new URI("foo:baz")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo:/bar"), new URI("foo:baz")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo:/bar"), new URI("foo:/baz")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo:/bar"), new URI("/baz")));
		assertFalse(IuWebUtils.isRootOf(new URI("bar:/foo"), new URI("foo:/bar")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://baz/bar")));
		assertTrue(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://bar/baz/foo")));
		assertTrue(IuWebUtils.isRootOf(new URI("foo://bar/baz/"), new URI("foo://bar/baz/foo")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://bar/bazfoo")));
		assertTrue(IuWebUtils.isRootOf(new URI("foo://bar"), new URI("foo://bar/baz")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://bar/baz/%2E%2Ffoo")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://bar/baz/%2E%2E")));
	}

	@Test
	public void testIsRootRejectsEncodedTraversal() throws URISyntaxException {
		final var root = new URI("https://h/api");
		// each of these decodes to a path outside the root, or to one a server may
		// route differently than its raw form suggests
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/%2e%2e/admin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/%2E%2E/admin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/.%2e/admin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/%2e%2e")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/%2e/x")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/%2e")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api%2F..%2Fadmin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/..%2Fadmin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/..%5Cadmin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/%5C..%5C..%5Cadmin")));
		assertFalse(IuWebUtils.isRootOf(new URI("https://h/api/"), new URI("https://h/api/..%5cadmin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api;x=y/admin")));
		// an escaped semicolon becomes a path parameter behind a decoding front end
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/..%3B/admin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/..%3b/admin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/a%3Bb")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/..;/admin")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api/../admin")));
		// root with an empty path still rejects a suspicious resource
		assertFalse(IuWebUtils.isRootOf(new URI("https://h"), new URI("https://h/%2e%2e/admin")));

		// legitimate cases still match
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/v1/x")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/./v1/../x")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/a%2eb")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/caf%C3%A9")));
		assertTrue(IuWebUtils.isRootOf(new URI("https://h/api/"), new URI("https://h/api/v1")));
		assertTrue(IuWebUtils.isRootOf(new URI("https://h/my%20app"), new URI("https://h/my%20app/x")));
		// an encoded slash or backslash that stays within the root is allowed, as in
		// a Vault KV path naming a nested secret
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/foo%2Fbar")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/foo%5Cbar")));
		assertTrue(IuWebUtils.isRootOf(root, new URI("https://h/api/foo%2F%25bar")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/api%2Ffoo")));
		assertFalse(IuWebUtils.isRootOf(root, new URI("https://h/apix")));
	}

	@Test
	public void testIsRootSamePathDifferentQueryOrFragment() throws URISyntaxException {
		assertTrue(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://bar/baz?q=1")));
		assertTrue(IuWebUtils.isRootOf(new URI("foo://bar/baz"), new URI("foo://bar/baz#f")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz?q=1"), new URI("foo://bar/baz?q=2")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz?q=1"), new URI("foo://bar/baz#f")));
		assertTrue(IuWebUtils.isRootOf(new URI("foo://bar/baz/"), new URI("foo://bar/baz/?q=1")));
		assertFalse(IuWebUtils.isRootOf(new URI("foo://bar/baz/foo"), new URI("foo://bar/baz?q=1")));
	}

	@Test
	public void testBuildUriFromNull() {
		assertEquals(URI.create(""), IuWebUtils.buildUri(null));
		assertEquals(URI.create(""), IuWebUtils.buildUri(null, null, ""));
		assertEquals(URI.create("/foo"), IuWebUtils.buildUri(null, null, "foo"));
		assertEquals(URI.create("/bar"), IuWebUtils.buildUri(null, null, "foo", "../bar"));
	}

	@Test
	public void testBuildUriPreservesRoot() {
		assertEquals(URI.create("test://example.com//"), IuWebUtils.buildUri(URI.create("test://example.com//")));
		assertEquals(URI.create("test://example.com//foo"),
				IuWebUtils.buildUri(URI.create("test://example.com//"), "foo"));
	}

	@Test
	public void testBuildUriNormalizes() {
		assertEquals(URI.create("test://example.com/foo"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo"));
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/"));
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo//"));
		assertEquals(URI.create("test://example.com/foo/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo", "bar"));
		assertEquals(URI.create("test://example.com/foo/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/bar"));
		assertEquals(URI.create("test://example.com/foo/bar/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "/foo/", "/bar/"));
		assertEquals(URI.create("test://example.com/foo/bar/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "/foo/", ".", "/bar/"));
		assertEquals(URI.create("test://example.com/foo/bar/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "/foo//bar/"));
		assertEquals(URI.create("test://example.com/foo/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo//bar"));
		assertEquals(URI.create("test://example.com/foo/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/./bar"));
		assertEquals(URI.create("test://example.com/foo/%20/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/%20/bar"));
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/."));
		assertEquals(URI.create("test://example.com/foo/a/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/a/bar"));
		assertEquals(URI.create("test://example.com/foo/a/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/a", "bar"));
		assertEquals(URI.create("test://example.com/foo/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/a", "../bar"));
		assertEquals(URI.create("test://example.com/foo/ab/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/ab", "c/../bar"));
		assertEquals(URI.create("test://example.com/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com/"), "foo", "../bar"));
		assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.buildUri(URI.create("test://example.com/foo"), "../bar"));
		assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.buildUri(URI.create("test://example.com/a"), "../bar"));
		assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.buildUri(URI.create("test://example.com/foo"), "foo", "../../bar"));
	}

	@Test
	public void testBuildUriParentRefEdges() {
		assertEquals(URI.create("test://example.com/bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo", "../bar"));
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com/foo"), "bar/.."));
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com/foo/"), "bar/.."));
		assertEquals(URI.create("/"), IuWebUtils.buildUri(null, "a/.."));
		assertEquals(URI.create("/a"), IuWebUtils.buildUri(null, "./a"));
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.buildUri(null, ".."));
		assertEquals(URI.create("test://example.com/foo/bar/"),
				IuWebUtils.buildUri(URI.create("test://example.com/foo/"), "bar/baz/.."));
		assertEquals(URI.create("test://example.com/foo//"),
				IuWebUtils.buildUri(URI.create("test://example.com/foo//"), "bar/.."));
		assertEquals(URI.create("test://example.com/foo//baz"),
				IuWebUtils.buildUri(URI.create("test://example.com/foo//"), "bar/../baz"));
		assertEquals(URI.create("test://example.com//baz"),
				IuWebUtils.buildUri(URI.create("test://example.com//"), "./baz"));
		assertEquals(URI.create("test://example.com//baz"),
				IuWebUtils.buildUri(URI.create("test://example.com//"), "a/../baz"));
	}

	@Test
	public void testBuildUriLeavesATrailingSlash() {
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/"));
		assertEquals(URI.create("test://example.com/foo/"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo/", null));
	}

	@Test
	public void testBuildUriFragments() {
		assertEquals(URI.create("test://example.com/foo#bar"),
				IuWebUtils.buildUri(URI.create("test://example.com#bar"), "foo"));
		assertEquals(URI.create("test://example.com/foo#bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo#bar"));
		assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.buildUri(URI.create("test://example.com#baz"), "foo#bar"));
		assertEquals(URI.create("test://example.com/foo/bar#bar"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo//bar#bar"));
	}

	@Test
	public void testBuildUriQueries() {
		assertEquals(URI.create("test://example.com/foo?bar=baz"),
				IuWebUtils.buildUri(URI.create("test://example.com?bar=baz"), "foo"));
		assertEquals(URI.create("test://example.com/foo?bar=baz"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo?bar=baz"));
		assertEquals(URI.create("test://example.com/foo?bar=baz&baz=bar"),
				IuWebUtils.buildUri(URI.create("test://example.com?bar=baz"), "foo?baz=bar"));
		assertEquals(URI.create("test://example.com/foo?bar=baz&bar=foo"),
				IuWebUtils.buildUri(URI.create("test://example.com?bar=baz"), "foo?bar=foo"));
		assertEquals(URI.create("test://example.com/foo?a=%20&b=~"),
				IuWebUtils.buildUri(URI.create("test://example.com?a=%20&b=~"), "foo"));
		assertEquals(URI.create("test://example.com/foo/bar?bar=baz"),
				IuWebUtils.buildUri(URI.create("test://example.com"), "foo//bar?bar=baz"));
	}

	@Test
	public void testSpecificity() {
		assertEquals(0, IuWebUtils.specificity(null));
		assertEquals(0, IuWebUtils.specificity(URI.create("test:example")));
		assertEquals(0, IuWebUtils.specificity(URI.create("test://example.com")));
		assertEquals(1, IuWebUtils.specificity(URI.create("test://example.com/")));
		assertEquals(2, IuWebUtils.specificity(URI.create("test://example.com/foo")));
		assertEquals(3, IuWebUtils.specificity(URI.create("test://example.com/foo/")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/bar")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo//bar")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/./bar")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/a")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/.a")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/a.")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/aa")));
		assertEquals(4, IuWebUtils.specificity(URI.create("test://example.com/foo/%2E%2E")));
		assertEquals(3, IuWebUtils.specificity(URI.create("test://example.com/foo/.")));
		assertEquals(2, IuWebUtils.specificity(URI.create("test://example.com/foo/../bar")));
		assertEquals(2, IuWebUtils.specificity(URI.create("test://example.com/foo%2Fbar")));
		assertEquals(1, IuWebUtils.specificity(URI.create("test://example.com/foo/..")));
	}

	@Test
	public void testIsMoreSpecific() {
		assertFalse(IuWebUtils.isMoreSpecific(null, URI.create("test://example.com/foo/bar")));
		assertTrue(IuWebUtils.isMoreSpecific(URI.create("test://example.com/foo/bar"), null));
		assertFalse(IuWebUtils.isMoreSpecific(URI.create("test://example.com/foo/"),
				URI.create("test://example.com/foo/bar")));
		assertFalse(
				IuWebUtils.isMoreSpecific(URI.create("test://example.com/foo"), URI.create("test://example.com/foo/")));
		assertTrue(
				IuWebUtils.isMoreSpecific(URI.create("test://example.com/foo/"), URI.create("test://example.com/foo")));
		assertTrue(IuWebUtils.isMoreSpecific(URI.create("test://example.com/foo/bar"),
				URI.create("test://example.com/foo")));
		assertFalse(
				IuWebUtils.isMoreSpecific(URI.create("test://example.com/foo"), URI.create("test://example.com/foo")));
	}

	@Test
	public void testIsPreferred() {
		assertTrue(IuWebUtils.isPreferred(URI.create("test://example.com/foo/bar"),
				URI.create("test://example.com/foo"), null));
		assertTrue(IuWebUtils.isPreferred(URI.create("test://example.com/foo/bar"),
				URI.create("test://example.com/foo"), URI.create("test://example.com")));
		assertFalse(IuWebUtils.isPreferred(URI.create("test://example.com/foo/bar"),
				URI.create("test://example.com/foo"), URI.create("test://example.com/foo/")));
		assertFalse(IuWebUtils.isPreferred(URI.create("test://example.com/foo/bar"), null,
				URI.create("test://example.com/foo/")));
		assertFalse(IuWebUtils.isPreferred(URI.create("test://example.com/foo/bar"),
				URI.create("test://example.com/bar/"), URI.create("test://example.com/foo/")));
		assertTrue(IuWebUtils.isPreferred(URI.create("test://example.com/foo/bar/baz"),
				URI.create("test://example.com/foo/bar"), URI.create("test://example.com/foo")));
		assertFalse(IuWebUtils.isPreferred(URI.create("test://example.com/foo/baz"),
				URI.create("test://example.com/foo/bar"), URI.create("test://example.com/foo")));
	}

	@Test
	public void testEmptyString() {
		assertTrue(assertQueryString("?").isEmpty());
	}

	@Test
	public void testSingleParamQueryString() {
		final var parsed = assertQueryString("foo=bar");
		assertEquals("bar", parsed.get("foo").iterator().next());
	}

	@Test
	public void testSingleParamWithNoValue() {
		final var parsed = IuWebUtils.parseQueryString("foo");
		assertEquals("", parsed.get("foo").iterator().next());
		assertEquals("foo=", IuWebUtils.createQueryString(parsed));
	}

	@Test
	public void testParamWithNoValueThenAnotherWith() {
		final var parsed = IuWebUtils.parseQueryString("foo&bar=baz&foo&baz=bar&foo");
		assertEquals("", parsed.get("foo").iterator().next());
		assertEquals("baz", parsed.get("bar").iterator().next());
		assertEquals("bar", parsed.get("baz").iterator().next());
		assertEquals("foo=&foo=&foo=&bar=baz&baz=bar", IuWebUtils.createQueryString(parsed));
	}

	@Test
	public void testComplexQueryString() {
		final var parsed = assertQueryString("foo=bar&bar=baz&bar=foo");
		assertEquals("bar", parsed.get("foo").iterator().next());
		final var bar = parsed.get("bar").iterator();
		assertEquals("baz", bar.next());
		assertEquals("foo", bar.next());
	}

	@Test
	public void testHeaderWithNoNamedElements() {
		final var parsed = IuWebUtils.parseHeader("a b c");
		assertEquals("a b c", parsed.get(""));
	}

	@Test
	public void testHeaderWithNamedElements() {
		final var parsed = IuWebUtils.parseHeader("a; b; c=d; e");
		assertEquals("a", parsed.get(""));
		assertEquals("", parsed.get("b"));
		assertEquals("d", parsed.get("c"));
		assertEquals("", parsed.get("e"));
	}

	@Test
	public void testNormalizeHeaderName() {
		assertEquals("Content-Type", IuWebUtils.normalizeHeaderName("cONtENt-tYPe"));
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.normalizeHeaderName("!@#$"));
	}

	@Test
	public void testDescribeStatus() {
		assertEquals("100 CONTINUE", IuWebUtils.describeStatus(100));
		assertEquals("101 SWITCHING PROTOCOLS", IuWebUtils.describeStatus(101));
		assertEquals("200 OK", IuWebUtils.describeStatus(200));
		assertEquals("201 CREATED", IuWebUtils.describeStatus(201));
		assertEquals("202 ACCEPTED", IuWebUtils.describeStatus(202));
		assertEquals("203 NON AUTHORITATIVE INFORMATION", IuWebUtils.describeStatus(203));
		assertEquals("204 NO CONTENT", IuWebUtils.describeStatus(204));
		assertEquals("205 RESET CONTENT", IuWebUtils.describeStatus(205));
		assertEquals("206 PARTIAL CONTENT", IuWebUtils.describeStatus(206));
		assertEquals("300 MULTIPLE CHOICES", IuWebUtils.describeStatus(300));
		assertEquals("301 MOVED PERMANENTLY", IuWebUtils.describeStatus(301));
		assertEquals("302 FOUND", IuWebUtils.describeStatus(302));
		assertEquals("303 SEE OTHER", IuWebUtils.describeStatus(303));
		assertEquals("304 NOT MODIFIED", IuWebUtils.describeStatus(304));
		assertEquals("305 USE PROXY", IuWebUtils.describeStatus(305));
		assertEquals("307 TEMPORARY REDIRECT", IuWebUtils.describeStatus(307));
		assertEquals("400 BAD REQUEST", IuWebUtils.describeStatus(400));
		assertEquals("401 UNAUTHORIZED", IuWebUtils.describeStatus(401));
		assertEquals("402 PAYMENT REQUIRED", IuWebUtils.describeStatus(402));
		assertEquals("403 FORBIDDEN", IuWebUtils.describeStatus(403));
		assertEquals("404 NOT FOUND", IuWebUtils.describeStatus(404));
		assertEquals("405 METHOD NOT ALLOWED", IuWebUtils.describeStatus(405));
		assertEquals("406 NOT ACCEPTABLE", IuWebUtils.describeStatus(406));
		assertEquals("407 PROXY AUTHENTICATION REQUIRED", IuWebUtils.describeStatus(407));
		assertEquals("408 REQUEST TIMEOUT", IuWebUtils.describeStatus(408));
		assertEquals("409 CONFLICT", IuWebUtils.describeStatus(409));
		assertEquals("410 GONE", IuWebUtils.describeStatus(410));
		assertEquals("411 LENGTH REQUIRED", IuWebUtils.describeStatus(411));
		assertEquals("412 PRECONDITION FAILED", IuWebUtils.describeStatus(412));
		assertEquals("413 REQUEST ENTITY TOO LARGE", IuWebUtils.describeStatus(413));
		assertEquals("414 REQUEST URI TOO LONG", IuWebUtils.describeStatus(414));
		assertEquals("415 UNSUPPORTED MEDIA TYPE", IuWebUtils.describeStatus(415));
		assertEquals("416 REQUESTED RANGE NOT SATISFIABLE", IuWebUtils.describeStatus(416));
		assertEquals("417 EXPECTATION FAILED", IuWebUtils.describeStatus(417));
		assertEquals("500 INTERNAL SERVER ERROR", IuWebUtils.describeStatus(500));
		assertEquals("501 NOT IMPLEMENTED", IuWebUtils.describeStatus(501));
		assertEquals("502 BAD GATEWAY", IuWebUtils.describeStatus(502));
		assertEquals("503 SERVICE UNAVAILABLE", IuWebUtils.describeStatus(503));
		assertEquals("504 GATEWAY TIMEOUT", IuWebUtils.describeStatus(504));
		assertEquals("505 HTTP VERSION NOT SUPPORTED", IuWebUtils.describeStatus(505));
		assertEquals("34 UNKNOWN", IuWebUtils.describeStatus(34));
	}

	@Test
	public void testInetAddress() {
		try (final var mockInetAddress = mockStatic(InetAddress.class)) {
			final var a = mock(InetAddress.class);
			mockInetAddress.when(() -> InetAddress.getByName("foo")).thenReturn(a);
			assertSame(a, IuWebUtils.getInetAddress("foo"));
			assertSame(a, IuWebUtils.getInetAddress("foo"));
			mockInetAddress.verify(() -> InetAddress.getByName("foo"));
		}
	}

	@Test
	public void testCidrRange() throws Throwable {
		assertTrue(IuWebUtils.isInetAddressInRange(IuWebUtils.getInetAddress("10.0.1.255"), "10.0.0.0/23"));
		assertTrue(IuWebUtils.isInetAddressInRange(IuWebUtils.getInetAddress("10.0.0.0"), "10.0.0.0/23"));
		assertFalse(IuWebUtils.isInetAddressInRange(IuWebUtils.getInetAddress("10.0.2.10"), "10.0.0.0/23"));
		assertTrue(IuWebUtils.isInetAddressInRange(IuWebUtils.getInetAddress("10.0.0.0"), "10.0.0.0"));
		assertTrue(IuWebUtils.isInetAddressInRange(IuWebUtils.getInetAddress("10.0.128.64"), "10.0.0.0/16"));
		assertFalse(IuWebUtils.isInetAddressInRange(IuWebUtils.getInetAddress("10.1.128.64"), "10.0.0.0/16"));
	}

	@Test
	public void testVchar() {
		assertFalse(IuWebUtils.vchar(' '));
		assertTrue(IuWebUtils.vchar('!'));
		assertTrue(IuWebUtils.vchar('~'));
		assertFalse(IuWebUtils.vchar((char) 127));
	}

	@Test
	public void testVisibleAsciiTooShort() {
		assertFalse(IuWebUtils.isVisibleAscii("", 1));
	}

	@Test
	public void testVisibleAsciiTooLong() {
		final var b = new byte[1025];
		for (var i = 0; i < b.length; i++)
			b[i] = (byte) ThreadLocalRandom.current().nextInt(0x21, 0x7e);
		assertFalse(IuWebUtils.isVisibleAscii(new String(b), 16));
	}

	@Test
	public void testVisibleAsciiBadChars() {
		assertFalse(IuWebUtils.isVisibleAscii("\n", 1));
	}

	@Test
	public void testVisibleAsciiSuccess() {
		final var b = new byte[32];
		for (var i = 0; i < b.length; i++)
			b[i] = (byte) ThreadLocalRandom.current().nextInt(0x21, 0x7e);
		assertTrue(IuWebUtils.isVisibleAscii(new String(b), 16));
	}

	@Test
	public void testAlpha() {
		assertFalse(IuWebUtils.alpha('@'));
		assertTrue(IuWebUtils.alpha('A'));
		assertTrue(IuWebUtils.alpha('Z'));
		assertFalse(IuWebUtils.alpha('['));
		assertFalse(IuWebUtils.alpha('`'));
		assertTrue(IuWebUtils.alpha('a'));
		assertTrue(IuWebUtils.alpha('z'));
		assertFalse(IuWebUtils.alpha('{'));
	}

	@Test
	public void testDigit() {
		assertFalse(IuWebUtils.digit('/'));
		assertTrue(IuWebUtils.digit('0'));
		assertTrue(IuWebUtils.digit('9'));
		assertFalse(IuWebUtils.digit(':'));
	}

	@Test
	public void testObsText() {
		assertFalse(IuWebUtils.obsText((char) 0x7f));
		assertTrue(IuWebUtils.obsText((char) 0x80));
		assertTrue(IuWebUtils.obsText((char) 0xff));
		assertFalse(IuWebUtils.obsText((char) 0x100));
	}

	@Test
	public void testToken68() {
		assertEquals(0, IuWebUtils.token68("", 0));
		assertEquals(6, IuWebUtils.token68("foobar", 0));
		assertEquals(6, IuWebUtils.token68("f00b~r", 0));
		assertEquals(4, IuWebUtils.token68("f00b@r", 0));
		assertEquals(5, IuWebUtils.token68("f00b=r", 0));
		assertEquals(8, IuWebUtils.token68("f00b~r==", 0));
	}

	@Test
	public void testTchar() {
		assertTrue(IuWebUtils.tchar('A'));
		assertTrue(IuWebUtils.tchar('0'));
		assertTrue(IuWebUtils.tchar('-'));
		assertFalse(IuWebUtils.tchar('='));
	}

	@Test
	public void testToken() {
		assertEquals(0, IuWebUtils.token("", 0));
		assertEquals(6, IuWebUtils.token("foobar", 0));
		assertEquals(6, IuWebUtils.token("f00b~r", 0));
		assertEquals(4, IuWebUtils.token("f00b@r", 0));
		assertEquals(4, IuWebUtils.token("f00b=r", 0));
		assertEquals(5, IuWebUtils.token("f00ba=", 0));
		assertEquals(6, IuWebUtils.token("f00b~r==", 0));
	}

	@Test
	public void testBws() {
		assertEquals(0, IuWebUtils.bws("", 0));
		assertEquals(2, IuWebUtils.bws("  ", 0));
		assertEquals(1, IuWebUtils.bws("\t", 0));
		assertEquals(1, IuWebUtils.bws("\ta", 0));
		assertEquals(0, IuWebUtils.bws("foobar", 0));
		assertEquals(2, IuWebUtils.bws("  foobar", 0));
		assertEquals(1, IuWebUtils.bws("\tfoobar", 0));
	}

	@Test
	public void testSp() {
		assertEquals(0, IuWebUtils.sp("", 0));
		assertEquals(2, IuWebUtils.sp("  ", 0));
		assertEquals(1, IuWebUtils.sp(" ", 0));
		assertEquals(1, IuWebUtils.sp(" a", 0));
		assertEquals(0, IuWebUtils.sp("foobar", 0));
		assertEquals(2, IuWebUtils.sp("  foobar", 0));
		assertEquals(1, IuWebUtils.sp(" foobar", 0));
	}

	@Test
	public void testQdtext() {
		assertTrue(IuWebUtils.qdtext('\t'));
		assertTrue(IuWebUtils.qdtext(' '));
		assertTrue(IuWebUtils.qdtext('!'));
		assertFalse(IuWebUtils.qdtext('\"'));
		assertTrue(IuWebUtils.qdtext('#'));
		assertTrue(IuWebUtils.qdtext('['));
		assertFalse(IuWebUtils.qdtext('\\'));
		assertFalse(IuWebUtils.qdtext('\"'));
		assertTrue(IuWebUtils.qdtext(']'));
		assertTrue(IuWebUtils.qdtext('~'));
		assertFalse(IuWebUtils.qdtext((char) 0x7f));
		assertTrue(IuWebUtils.qdtext('\200'));
	}

	@Test
	public void testCtext() {
		assertTrue(IuWebUtils.ctext('\t'));
		assertFalse(IuWebUtils.ctext('\f'));
		assertTrue(IuWebUtils.ctext(' '));
		assertTrue(IuWebUtils.ctext('!'));
		assertFalse(IuWebUtils.ctext('('));
		assertFalse(IuWebUtils.ctext(')'));
		assertTrue(IuWebUtils.ctext('*'));
		assertTrue(IuWebUtils.ctext('['));
		assertFalse(IuWebUtils.ctext('\\'));
		assertTrue(IuWebUtils.ctext(']'));
		assertTrue(IuWebUtils.ctext('~'));
		assertFalse(IuWebUtils.ctext((char) 0x7f));
		assertTrue(IuWebUtils.ctext('\200'));
	}

	@Test
	public void testQuotedPair() {
		assertEquals(0, IuWebUtils.quotedPair("", 0));
		assertEquals(0, IuWebUtils.quotedPair("\\", 0));
		assertEquals(0, IuWebUtils.quotedPair("ab", 0));
		assertEquals(0, IuWebUtils.quotedPair("\\\f", 0));
		assertEquals(2, IuWebUtils.quotedPair("\\\t", 0));
		assertEquals(2, IuWebUtils.quotedPair("\\ ", 0));
		assertEquals(2, IuWebUtils.quotedPair("\\\"", 0));
		assertEquals(2, IuWebUtils.quotedPair("\\\200", 0));
	}

	@Test
	public void testQuotedString() {
		assertEquals(0, IuWebUtils.quotedString("", 0));
		assertEquals(0, IuWebUtils.quotedString("foobar", 0));
		assertEquals(0, IuWebUtils.quotedString("\"foobar", 0));
		assertEquals(0, IuWebUtils.quotedString("\"foobar\\", 0));
		assertEquals(0, IuWebUtils.quotedString("\"foobar\\\"", 0));
		assertEquals(8, IuWebUtils.quotedString("\"foobar\"", 0));
		assertEquals(10, IuWebUtils.quotedString("\"foo\\\"bar\"", 0));
	}

	@Test
	public void testCreateChallenge() {
		final var realm = IdGenerator.generateId();
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.createChallenge("Basic", Map.of()));
		assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.createChallenge("Basic\0", Map.of("realm", realm)));
		assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.createChallenge("Basic", Map.of("realm", realm + "\f")));
		assertEquals("Basic realm=\"" + realm + " \t\"",
				IuWebUtils.createChallenge("Basic", Map.of("realm", realm + " \t")));

		final Map<String, String> params = new LinkedHashMap<>();
		params.put("realm", realm);
		assertEquals("Basic realm=\"" + realm + "\"", IuWebUtils.createChallenge("Basic", params));

		params.put("foo/bar", "");
		assertEquals("Basic realm=\"" + realm + "\" foo/bar", IuWebUtils.createChallenge("Basic", params));
		params.put("foo/bar", " ");
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.createChallenge("Basic", params));
		params.remove("foo/bar");

		params.put("foo\fbar", "");
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.createChallenge("Basic", params));
		params.remove("foo\fbar");

		params.put("foobar", "");
		assertEquals("Basic realm=\"" + realm + "\" foobar", IuWebUtils.createChallenge("Basic", params));
	}

	@Test
	public void testParseChallenge() {
		final var realm = IdGenerator.generateId();
		var wwwAuth = IuWebUtils.parseAuthenticateHeader("Basic realm=\"" + realm + "\"");
		var challenge = wwwAuth.next();
		assertEquals("Basic", challenge.getAuthScheme());
		assertEquals(realm, challenge.getRealm());
		assertTrue(challenge.getParameters().isEmpty());
		assertFalse(wwwAuth.hasNext());

		final var realm2 = IdGenerator.generateId();
		wwwAuth = IuWebUtils.parseAuthenticateHeader(
				"Basic realm=\"" + realm + "\"\t, Bearer realm=\"" + realm2 + "\" scope=\"foobar\"");
		challenge = wwwAuth.next();
		assertEquals("Basic", challenge.getAuthScheme());
		assertEquals(realm, challenge.getRealm());
		assertTrue(challenge.getParameters().isEmpty());
		assertTrue(wwwAuth.hasNext());
		challenge = wwwAuth.next();
		assertEquals("Bearer", challenge.getAuthScheme());
		assertEquals(realm2, challenge.getRealm());
		assertEquals(Map.of("scope", "foobar"), challenge.getParameters());
		assertFalse(wwwAuth.hasNext());

		wwwAuth = IuWebUtils.parseAuthenticateHeader("Basic realm=\"" + realm + "\" foo/bar");
		challenge = wwwAuth.next();
		assertEquals("Basic", challenge.getAuthScheme());
		assertEquals(realm, challenge.getRealm());
		assertEquals(Map.of("foo/bar", ""), challenge.getParameters());
		assertFalse(wwwAuth.hasNext());

		wwwAuth = IuWebUtils.parseAuthenticateHeader("Basic realm=" + realm);
		challenge = wwwAuth.next();
		assertEquals("Basic", challenge.getAuthScheme());
		assertEquals(realm, challenge.getRealm());
		assertTrue(challenge.getParameters().isEmpty());
		assertFalse(wwwAuth.hasNext());

		wwwAuth = IuWebUtils.parseAuthenticateHeader("Basic");
		challenge = wwwAuth.next();
		assertEquals("Basic", challenge.getAuthScheme());
		assertNull(challenge.getRealm());
		assertTrue(challenge.getParameters().isEmpty());
		assertFalse(wwwAuth.hasNext());

		wwwAuth = IuWebUtils.parseAuthenticateHeader("Basic realm");
		challenge = wwwAuth.next();
		assertEquals("Basic", challenge.getAuthScheme());
		assertEquals("", challenge.getRealm());
		assertTrue(challenge.getParameters().isEmpty());
		assertFalse(wwwAuth.hasNext());

		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseAuthenticateHeader("/").next());
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseAuthenticateHeader("Basic realm ").next());
		assertEquals("expected quoted-string at 12", assertThrows(IllegalArgumentException.class,
				() -> IuWebUtils.parseAuthenticateHeader("Basic realm=\"foobar").next()).getMessage());
		assertEquals("invalid auth-param at 47",
				assertThrows(IllegalArgumentException.class,
						() -> IuWebUtils.parseAuthenticateHeader("Basic realm=\"" + realm + "\" \f").next())
						.getMessage());
	}

	@Test
	public void testComment() {
		assertEquals(0, IuWebUtils.comment("foobar", 0));
		assertEquals(0, IuWebUtils.comment("(foobar", 0));
		assertEquals(9, IuWebUtils.comment("(foo\\bar)", 0));
		assertEquals(0, IuWebUtils.comment("(foo(bar)", 0));
		assertEquals(10, IuWebUtils.comment("(foo(bar))", 0));
		assertEquals(0, IuWebUtils.comment("(\foobar)", 0));
	}

	@Test
	public void testProduct() {
		assertEquals(6, IuWebUtils.product("foobar", 0));
		assertEquals(3, IuWebUtils.product("foo(bar)", 0));
		assertEquals(0, IuWebUtils.product("(foobar)", 0));
		assertEquals(0, IuWebUtils.product("foobar/", 0));
		assertEquals(12, IuWebUtils.product("foobar/1.2.3", 0));
	}

	@Test
	public void testUserAgent() {
		assertDoesNotThrow(() -> IuWebUtils.validateUserAgent("foobar"));
		assertDoesNotThrow(() -> IuWebUtils.validateUserAgent("foo (bar)"));
		assertDoesNotThrow(() -> IuWebUtils.validateUserAgent("foo\tbar"));
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.validateUserAgent("foobar/"));
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.validateUserAgent("foo(bar)"));
		assertThrows(IllegalArgumentException.class, () -> IuWebUtils.validateUserAgent("foo\t\f(bar)"));
	}

	@Test
	public void testCookieOctet() {
		assertFalse(IuWebUtils.cookieOctet(' '));
		assertTrue(IuWebUtils.cookieOctet('!'));
		assertFalse(IuWebUtils.cookieOctet('\"'));
		assertTrue(IuWebUtils.cookieOctet('#'));
		assertFalse(IuWebUtils.cookieOctet(','));
		assertTrue(IuWebUtils.cookieOctet('-'));
		assertFalse(IuWebUtils.cookieOctet(';'));
		assertTrue(IuWebUtils.cookieOctet('<'));
		assertFalse(IuWebUtils.cookieOctet('\\'));
		assertTrue(IuWebUtils.cookieOctet(']'));
		assertFalse(IuWebUtils.cookieOctet((char) 0x7f));
	}

	@Test
	public void testCookieValue() {
		final var value = IdGenerator.generateId();
		assertEquals(0, IuWebUtils.cookieValue("", 0));
		assertEquals(value.length(), IuWebUtils.cookieValue(value, 0));
		assertEquals(value.length(), IuWebUtils.cookieValue(value + ";", 0));
		assertEquals("unterminated '\"' at 1",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.cookieValue("\"", 0)).getMessage());
		assertEquals("unterminated '\"' at 33",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.cookieValue("\"" + value, 0))
						.getMessage());
		assertEquals("unterminated '\"' at 33",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.cookieValue("\"" + value + ';', 0))
						.getMessage());
		assertEquals(value.length() + 2, IuWebUtils.cookieValue("\"" + value + "\"", 0));
		assertEquals(value.length() + 4, IuWebUtils.cookieValue("\"!" + value + "+\"", 0));
	}

	@Test
	public void testCookieHeaderInvalidName() {
		final var name = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader("[" + name + "]=" + value);
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var error = assertThrows(IllegalArgumentException.class, cookieIterator::next);
		assertEquals("invalid cookie-name at 0", error.getMessage());
	}

	@Test
	public void testCookieHeaderMissingEquals() {
		final var name = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name);
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var error = assertThrows(IllegalArgumentException.class, cookieIterator::next);
		assertEquals("expected '=' at 32", error.getMessage());
	}

	@Test
	public void testCookieHeaderMissingEqualsOnFirstCookie() {
		final var name = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "; " + IdGenerator.generateId() + "=");
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var error = assertThrows(IllegalArgumentException.class, cookieIterator::next);
		assertEquals("expected '=' at 32", error.getMessage());
	}

	@Test
	public void testCookieHeaderSingleCookie() {
		final var name = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "=" + value);
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var cookie = cookieIterator.next();
		assertEquals(name, cookie.getName());
		assertEquals(value, cookie.getValue());
		assertFalse(cookieIterator.hasNext());
	}

	@Test
	public void testCookieHeaderBlankCookie() {
		final var name = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "=");
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var cookie = cookieIterator.next();
		assertEquals(name, cookie.getName());
		assertEquals("", cookie.getValue());
		assertFalse(cookieIterator.hasNext());
	}

	@Test
	public void testCookieHeaderQuotedCookie() {
		final var name = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "=\"" + value + "\"");
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var cookie = cookieIterator.next();
		assertEquals(name, cookie.getName());
		assertEquals(value, cookie.getValue());
		assertFalse(cookieIterator.hasNext());
	}

	@Test
	public void testCookieHeaderMultipleCookies() {
		final var name = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var name2 = IdGenerator.generateId();
		final var value2 = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "=" + value + "; " + name2 + "=" + value2);
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var cookie = cookieIterator.next();
		assertEquals(name, cookie.getName());
		assertEquals(value, cookie.getValue());
		assertTrue(cookieIterator.hasNext());
		final var cookie2 = cookieIterator.next();
		assertEquals(name2, cookie2.getName());
		assertEquals(value2, cookie2.getValue());
		assertFalse(cookieIterator.hasNext());
	}

	@Test
	public void testCookieHeaderTrailingGarbage() {
		final var name = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "=" + value + "  ;");
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var error = assertThrows(IllegalArgumentException.class, cookieIterator::next);
		assertEquals("expected ';' at 65", error.getMessage());
	}

	@Test
	public void testCookieHeaderTrailingGarbage2() {
		final var name = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var cookies = IuWebUtils.parseCookieHeader(name + "=" + value + ";;");
		final var cookieIterator = cookies.iterator();
		assertTrue(cookieIterator.hasNext());
		final var error = assertThrows(IllegalArgumentException.class, cookieIterator::next);
		assertEquals("expected ' ' at 66", error.getMessage());
	}

	@Test
	public void testForwardedHeaderRfc7239() {
		var parsed = IuWebUtils.parseForwardedHeader("for=\"_gazonk\"");
		assertEquals("_gazonk", parsed.getFor());
		assertNull(parsed.getBy());
		assertNull(parsed.getHost());
		assertNull(parsed.getProto());

		parsed = IuWebUtils.parseForwardedHeader("For=\"[2001:db8:cafe::17]:4711\"");
		assertEquals("[2001:db8:cafe::17]:4711", parsed.getFor());
		assertNull(parsed.getBy());
		assertNull(parsed.getHost());
		assertNull(parsed.getProto());

		parsed = IuWebUtils.parseForwardedHeader("for=192.0.2.60;proto=http;by=203.0.113.43");
		assertEquals("192.0.2.60", parsed.getFor());
		assertEquals("203.0.113.43", parsed.getBy());
		assertNull(parsed.getHost());
		assertEquals("http", parsed.getProto());
	}

	@Test
	public void testBlankForwardedHeader() {
		assertEquals("expected token at 0",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseForwardedHeader(" ")).getMessage());
	}

	@Test
	public void testMissingEqInForwardedHeader() {
		assertEquals("expected '=' at 1",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseForwardedHeader("a")).getMessage());
		assertEquals("expected '=' at 1",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseForwardedHeader("a ")).getMessage());
	}

	@Test
	public void testEmptyHost() {
		var parsed = IuWebUtils.parseForwardedHeader("host=");
		assertNull(parsed.getFor());
		assertNull(parsed.getBy());
		assertEquals("", parsed.getHost());
		assertNull(parsed.getProto());
	}

	@Test
	public void testUnterminatedQuoteInForwarded() {
		assertEquals("unterminated '\"' at 2",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseForwardedHeader("a=\""))
						.getMessage());
	}

	@Test
	public void testInvalidNameInForwarded() {
		assertEquals("unexpected name a",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseForwardedHeader("a=\"b\""))
						.getMessage());
	}

	@Test
	public void testGarbageAfterForwarded() {
		assertEquals("expected ';' at 6",
				assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseForwardedHeader("by=\"b\" "))
						.getMessage());
	}

	@Test
	public void testDecOctet() {
		assertEquals(0, IuWebUtils.decOctet("", 0));
		assertEquals(0, IuWebUtils.decOctet(".", 0));
		assertEquals(1, IuWebUtils.decOctet("0", 0));
		assertEquals(1, IuWebUtils.decOctet("0.", 0));
		assertEquals(1, IuWebUtils.decOctet("01", 0));
		assertEquals(2, IuWebUtils.decOctet("10", 0));
		assertEquals(2, IuWebUtils.decOctet("10.", 0));
		assertEquals(3, IuWebUtils.decOctet("101", 0));
		assertEquals(3, IuWebUtils.decOctet("101.", 0));
		assertEquals(1, IuWebUtils.decOctet("2", 0));
		assertEquals(1, IuWebUtils.decOctet("2.", 0));
		assertEquals(2, IuWebUtils.decOctet("23", 0));
		assertEquals(2, IuWebUtils.decOctet("23.", 0));
		assertEquals(2, IuWebUtils.decOctet("25", 0));
		assertEquals(2, IuWebUtils.decOctet("25.", 0));
		assertEquals(3, IuWebUtils.decOctet("234", 0));
		assertEquals(3, IuWebUtils.decOctet("234.", 0));
		assertEquals(3, IuWebUtils.decOctet("249", 0));
		assertEquals(3, IuWebUtils.decOctet("249.", 0));
		assertEquals(3, IuWebUtils.decOctet("254", 0));
		assertEquals(3, IuWebUtils.decOctet("254.", 0));
		assertEquals(2, IuWebUtils.decOctet("256.", 0));
		assertEquals(2, IuWebUtils.decOctet("260", 0));
		assertEquals(1, IuWebUtils.decOctet("3", 0));
		assertEquals(1, IuWebUtils.decOctet("3.", 0));
		assertEquals(2, IuWebUtils.decOctet("32", 0));
		assertEquals(2, IuWebUtils.decOctet("32.", 0));
		assertEquals(2, IuWebUtils.decOctet("323.", 0));
		assertEquals(2, IuWebUtils.decOctet("32~", 0));
		assertEquals(2, IuWebUtils.decOctet("32 ", 0));
	}

	@Test
	public void testIpV4() {
		assertFalse(IuWebUtils.isIPv4Address(null));
		assertFalse(IuWebUtils.isIPv4Address(""));
		assertFalse(IuWebUtils.isIPv4Address("0"));
		assertFalse(IuWebUtils.isIPv4Address("00"));
		assertFalse(IuWebUtils.isIPv4Address("0.0"));
		assertFalse(IuWebUtils.isIPv4Address("0.0.0."));
		assertTrue(IuWebUtils.isIPv4Address("0.0.0.0"));
		assertFalse(IuWebUtils.isIPv4Address("0.0.0.0 "));
	}

	@Test
	public void testHexdig() {
		assertTrue(IuWebUtils.hexdig('0'));
		assertFalse(IuWebUtils.hexdig('@'));
		assertTrue(IuWebUtils.hexdig('A'));
		assertTrue(IuWebUtils.hexdig('F'));
		assertFalse(IuWebUtils.hexdig('G'));
		assertTrue(IuWebUtils.hexdig('a'), Integer.toHexString('a'));
		assertTrue(IuWebUtils.hexdig('f'), Integer.toHexString('f'));
		assertFalse(IuWebUtils.hexdig('g'), Integer.toHexString('g'));
	}

	@Test
	public void testH16() {
		assertEquals(0, IuWebUtils.h16("", 0));
		assertEquals(1, IuWebUtils.h16("0", 0));
		assertEquals(2, IuWebUtils.h16("EFGH", 0));
		assertEquals(4, IuWebUtils.h16("8ACE", 0));
	}

	@Test
	public void testLs32() {
		assertEquals(0, IuWebUtils.ls32("", 0));
		assertEquals(0, IuWebUtils.ls32("0123", 0));
		assertEquals(0, IuWebUtils.ls32("0123:", 0));
		assertEquals(9, IuWebUtils.ls32("0123:4567", 0));
		assertEquals(8, IuWebUtils.ls32("10.1.2.3", 0));
		assertEquals(0, IuWebUtils.ls32("01234", 0));
	}

	@Test
	public void testIpV6() {
		assertFalse(IuWebUtils.isIPv6Address(null));
		assertFalse(IuWebUtils.isIPv6Address(""));
		assertFalse(IuWebUtils.isIPv6Address(" "));
		assertFalse(IuWebUtils.isIPv6Address("  "));
		assertFalse(IuWebUtils.isIPv6Address(": "));
		assertFalse(IuWebUtils.isIPv6Address("::"));
		assertTrue(IuWebUtils.isIPv6Address("::1"));
		assertFalse(IuWebUtils.isIPv6Address("0 "));
		assertEquals(0, IuWebUtils.parseIPv6Address("0", 0));
		assertFalse(IuWebUtils.isIPv6Address("0:1"));
		assertFalse(IuWebUtils.isIPv6Address("0:*"));
		assertFalse(IuWebUtils.isIPv6Address("0:2 "));
		assertFalse(IuWebUtils.isIPv6Address("0:3  "));
		assertFalse(IuWebUtils.isIPv6Address("::0:3::4:5"));
		assertTrue(IuWebUtils.isIPv6Address("::1:2:3:4:5"));
		assertTrue(IuWebUtils.isIPv6Address("::1:2:3:4:5:6:7"));
		assertFalse(IuWebUtils.isIPv6Address("1:2:3:4:5:6:7"));
		assertTrue(IuWebUtils.isIPv6Address("1:2:3:4:5:6:7:8"));
		assertTrue(IuWebUtils.isIPv6Address("1:2:3:4::"));
		assertEquals(9, IuWebUtils.parseIPv6Address("1:2:3:4::]", 0));
		assertFalse(IuWebUtils.isIPv6Address("1:2:3:4::]"));

		assertEquals(18, IuWebUtils.parseIPv6Address("2001:18e8:2:e::11e", 0));
		assertEquals(18, IuWebUtils.parseIPv6Address("2001:18e8:2:e::11e]", 0));
		assertEquals(0, IuWebUtils.parseIPv6Address("2001:18e8:2:e::11e ", 0));
		assertEquals(16, IuWebUtils.parseIPv6Address("1:2:3:4::5.6.7.8", 0));
		assertEquals(16, IuWebUtils.parseIPv6Address("1:2:3:4::5.6.7.8]", 0));
		assertEquals(20, IuWebUtils.parseIPv6Address("1:2:3:4:5:6:7.8.9.10", 0));
		assertEquals(20, IuWebUtils.parseIPv6Address("1:2:3:4:5:6:7.8.9.10]", 0));
		assertEquals(0, IuWebUtils.parseIPv6Address("1:2:3:4:5:6:7.8.9.10.", 0));
		assertEquals(0, IuWebUtils.parseIPv6Address("::0::FF00:01", 0));
		assertEquals(10, IuWebUtils.parseIPv6Address("0::FF00:01", 0));
		assertEquals(0, IuWebUtils.parseIPv6Address("0::FF00::01", 0));
	}

	@Test
	public void testIp() {
		assertTrue(IuWebUtils.isIPAddress("::1"));
		assertTrue(IuWebUtils.isIPAddress("127.0.0.1"));
		assertFalse(IuWebUtils.isIPAddress(""));
	}

	@Test
	public void testObf() {
		assertEquals(0, IuWebUtils.obf("", 0));
		assertEquals(0, IuWebUtils.obf("_", 0));
		assertEquals(7, IuWebUtils.obf("_a1_-.b:", 0));
		assertEquals(2, IuWebUtils.obf("_. ", 0));
	}

	@Test
	public void testNodeId() {
		assertNull(IuWebUtils.parseNodeIdentifier(null));
		assertNull(IuWebUtils.parseNodeIdentifier(""));
		assertNull(IuWebUtils.parseNodeIdentifier("unknown"));

		var a = IuWebUtils.parseNodeIdentifier("127.0.0.1:1234");
		assertEquals(IuWebUtils.getInetAddress("127.0.0.1").getHostName(), a.getHostName());
		assertEquals(1234, a.getPort());

		a = IuWebUtils.parseNodeIdentifier("[0::FF00:01]:5432");
		assertEquals(IuWebUtils.getInetAddress("0::FF00:01").getHostName(), a.getHostName());
		assertEquals(5432, a.getPort());

		var e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[g"));
		assertEquals("invalid IPv6 address", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1"));
		assertEquals("invalid IPv6 address", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1:2 "));
		assertEquals("invalid IPv6 address", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("_ "));
		assertEquals("invalid obfnode", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("_abc"));
		assertEquals("unknown obfnode", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("abc"));
		assertEquals("invalid nodename", e.getMessage());

		a = IuWebUtils.parseNodeIdentifier("[::1]");
		assertEquals(IuWebUtils.getInetAddress("::1").getHostName(), a.getHostName());
		assertEquals(0, a.getPort());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1]:"));
		assertEquals("empty node-port", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1]:_"));
		assertEquals("invalid obfport", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1]:_abc"));
		assertEquals("unknown obfport", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1]:abcdef"));
		assertEquals("invalid node-port", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1]:abcde"));
		assertEquals("invalid port", e.getMessage());

		e = assertThrows(IllegalArgumentException.class, () -> IuWebUtils.parseNodeIdentifier("[::1] "));
		assertEquals("expected ':' or end of node", e.getMessage());

		final var obfname = "_" + IdGenerator.generateId();
		final var obfport = "_" + IdGenerator.generateId();
		a = IuWebUtils.parseNodeIdentifier(obfname + ":" + obfport, s -> {
			assertEquals(obfname, s);
			return IuWebUtils.getInetAddress("::1");
		}, s -> {
			assertEquals(obfport, s);
			return 8780;
		});
		assertEquals(IuWebUtils.getInetAddress("::1").getHostName(), a.getHostName());
		assertEquals(8780, a.getPort());

	}

	private Map<String, ? extends Iterable<String>> assertQueryString(String qs) {
		final var parsed = IuWebUtils.parseQueryString(qs);
		if (qs.startsWith("?"))
			qs = qs.substring(1);
		assertEquals(qs, IuWebUtils.createQueryString(parsed));
		return parsed;
	}

}
