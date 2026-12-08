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
package iu.crypt;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.NoSuchAlgorithmException;
import java.security.cert.X509Certificate;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.EdECPublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.RSAPrivateKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.Level;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

import edu.iu.IdGenerator;
import edu.iu.IuIterable;
import edu.iu.IuText;
import edu.iu.client.IuHttp;
import edu.iu.client.IuJson;
import edu.iu.crypt.EphemeralKeys;
import edu.iu.crypt.PemEncoded;
import edu.iu.crypt.WebCertificateReference;
import edu.iu.crypt.WebEncryption.Encryption;
import edu.iu.crypt.WebKey;
import edu.iu.crypt.WebKey.Algorithm;
import edu.iu.crypt.WebKey.Operation;
import edu.iu.crypt.WebKey.Type;
import edu.iu.crypt.WebKey.Use;
import edu.iu.test.IuTest;
import edu.iu.test.IuTestLogger;

@SuppressWarnings("javadoc")
public class JwkTest extends CryptImplTestCase {

	@Test
	public void testOpsRoundTrip() {
		final var key = WebKey.builder(Type.EC_P256).algorithm(Algorithm.ES256).ephemeral()
				.ops(Operation.SIGN, Operation.VERIFY).build();
		assertEquals(Set.of(Operation.SIGN, Operation.VERIFY), WebKey.parse(key.toString()).getOps());
		assertEquals(Set.of(Operation.VERIFY), WebKey.parse(key.wellKnown().toString()).getOps());
	}

	@Test
	public void testEphemeralRequiresAlgorithm() {
		assertEquals("algorithm is required",
				assertThrows(NullPointerException.class, () -> WebKey.builder(Type.RAW).ephemeral()).getMessage());
	}

	@Test
	public void testNullParamIgnored() {
		final var id = IdGenerator.generateId();
		assertEquals(id, WebKey.builder(Type.RAW).keyId(null).keyId(id).keyId(null).key(new byte[16]).build()
				.getKeyId());
		assertEquals("duplicate definition for kid", assertThrows(IllegalArgumentException.class,
				() -> WebKey.builder(Type.RAW).keyId(id).keyId(IdGenerator.generateId())).getMessage());
	}

	@Test
	public void testUse() {
		assertEquals(Use.SIGN,
				WebKey.builder(Type.EC_P256).algorithm(Algorithm.ES256).ephemeral().use(Use.SIGN).build().getUse());
	}

	@Test
	public void testOps() {
		final var key = WebKey.builder(Type.EC_P256).algorithm(Algorithm.ES256).ephemeral()
				.ops(Operation.SIGN).build();
		assertEquals(Operation.SIGN, key.getOps().iterator().next(), key::toString);
	}

	@Test
	public void testEdCurve() {
		// For testing and demonstration purposes only.
		// NOT FOR PRODUCTION USE
		// $ openssl genpkey -algorithm ed25519 | tee /tmp/k
		// $ openssl pkey -pubout < /tmp/k
		final var text = "-----BEGIN PRIVATE KEY-----\n"
				+ "MC4CAQAwBQYDK2VwBCIEIE1WN1m6gOixo9+AJWGsFf4x3/3qX2bEGm8hZKLEiuSf\n" + "-----END PRIVATE KEY-----\n"
				+ "-----BEGIN PUBLIC KEY-----\n" + "MCowBQYDK2VwAyEAXyF4/YMJMAOzPvTLx7k1LCenfnj9pRQlBnjbaRF4pgM=\n"
				+ "-----END PUBLIC KEY-----\n";
		final var jwk = WebKey.builder(Type.ED25519).pem(text).build();
		assertNotNull(jwk.getPublicKey(), jwk::toString);
		assertNotNull(jwk.getPrivateKey(), jwk::toString);
		assertEquals(jwk, WebKey.builder(Type.ED25519).pem(new ByteArrayInputStream(text.getBytes())).build());
	}

	@Test
	public void testRsaNoCrt() throws InvalidKeySpecException, NoSuchAlgorithmException {
		final var rsa = (RSAPrivateCrtKey) EphemeralKeys.rsa("RSA", 2048).getPrivate();
		final var noCrt = KeyFactory.getInstance("RSA")
				.generatePrivate(new RSAPrivateKeySpec(rsa.getModulus(), rsa.getPrivateExponent()));
		assertEquals(noCrt, WebKey.builder(Type.RSA).key(noCrt).build().getPrivateKey());
	}

	@Test
	public void testRsaNoPrivate() throws InvalidKeySpecException, NoSuchAlgorithmException {
		final var rsa = EphemeralKeys.rsa("RSA", 2048).getPublic();
		assertEquals(rsa, WebKey.builder(Type.RSA).key(rsa).build().getPublicKey());
	}

	@Test
	public void testRsaMultiCrtUnsupported() throws InvalidKeySpecException, NoSuchAlgorithmException {
		final var json = CryptJsonAdapters.builder();
		((Jwk) WebKey.ephemeral(Algorithm.PS256)).append(json);
		json.put("oth", true);
		assertThrows(UnsupportedOperationException.class, () -> new Jwk(json.build()));
	}

	@Test
	public void testWellKnownSameSame() throws InvalidKeySpecException, NoSuchAlgorithmException {
		final var cert = mock(X509Certificate.class);
		final var encoded = IuText.utf8(IdGenerator.generateId());
		assertDoesNotThrow(() -> when(cert.getEncoded()).thenReturn(encoded));
		final var uri = URI.create(IdGenerator.generateId());
		try (final var mockPemEncoded = mockStatic(PemEncoded.class)) {
			mockPemEncoded.when(() -> PemEncoded.getCertificateChain(uri)).thenReturn(new X509Certificate[] { cert });
			mockPemEncoded.when(() -> PemEncoded.asCertificate(encoded)).thenReturn(cert);
			final var key = WebKey.builder(Type.EC_P384).cert(uri).build();
			final var wellKnown = key.wellKnown();
			assertEquals(WebKey.verify(key), wellKnown.getPublicKey());
			assertEquals(wellKnown, wellKnown.wellKnown());
		}
	}

	@Test
	public void testECFixedLength() {
		for (final var type : Set.of(Type.EC_P256, Type.EC_P384, Type.EC_P521)) {
			final var length = Jws.componentLength(type);
			// P-521's 66 octets carry one bit in the first; a key whose values
			// all have it set is rare
			KeyPair pair;
			java.security.interfaces.ECPublicKey pub;
			java.security.interfaces.ECPrivateKey priv;
			do {
				pair = EphemeralKeys.ec(WebKey.algorithmParams(type.algorithmParams));
				pub = (java.security.interfaces.ECPublicKey) pair.getPublic();
				priv = (java.security.interfaces.ECPrivateKey) pair.getPrivate();
			} while (type.equals(Type.EC_P521) //
					&& pub.getW().getAffineX().bitLength() > 520 //
					&& pub.getW().getAffineY().bitLength() > 520 //
					&& priv.getS().bitLength() > 520);

			final var jwk = WebKey.builder(type).key(pair).build();
			final var json = IuJson.parse(jwk.toString()).asJsonObject();
			for (final var name : Set.of("x", "y", "d"))
				assertEquals(length, IuText.base64Url(json.getString(name)).length, name);

			final var parsed = WebKey.parse(jwk.toString());
			assertEquals(jwk, parsed);
			assertEquals(pub, parsed.getPublicKey());
			assertEquals(priv, parsed.getPrivateKey());

			// minimal-length values, as some producers write them, still parse
			final var minimal = IuJson.object(json) //
					.add("x", IuText.base64Url(UnsignedBigInteger.bigInt(pub.getW().getAffineX()))) //
					.add("y", IuText.base64Url(UnsignedBigInteger.bigInt(pub.getW().getAffineY()))) //
					.add("d", IuText.base64Url(UnsignedBigInteger.bigInt(priv.getS()))) //
					.build();
			assertEquals(jwk, WebKey.parse(minimal.toString()));
		}
	}

	@Test
	public void testFixedLengthPads() {
		assertArrayEquals(new byte[] { 0, 0, 1, 2 }, JwkBuilder.fixedLength(BigInteger.valueOf(0x0102), 4));
		assertArrayEquals(new byte[] { (byte) 0xff, 1 }, JwkBuilder.fixedLength(BigInteger.valueOf(0xff01), 2));
		assertArrayEquals(new byte[3], JwkBuilder.fixedLength(BigInteger.ZERO, 3));
	}

	@Test
	public void testDifferentTypeNotEquals() {
		final var key = (Jwk) WebKey.builder(Type.EC_P384).build();
		final var key2 = (Jwk) WebKey.builder(Type.EC_P521).build();
		assertNotEquals(key, key2);
	}

	@Test
	public void testEqualsHashCode() {
		for (final var alg : Set.of(Algorithm.DIRECT, Algorithm.RSA_OAEP_256, Algorithm.ECDH_ES_A192KW)) {
			final var ao = (Jwk) (alg.equals(Algorithm.DIRECT) ? WebKey.builder(alg)
					.ephemeral(IuTest.rand(Encryption.class)).use(Use.ENCRYPT).ops(Operation.ENCRYPT)
					: WebKey.builder(alg).ephemeral(alg).use(alg.use).ops(alg.keyOps)).build();
			final var type = ao.getType();

			final var ab = CryptJsonAdapters.builder();
			ao.append(ab);
			final var a = ab.build();

			final var bo = (Jwk) (alg.equals(Algorithm.DIRECT) ? WebKey.builder(alg)
					.ephemeral(IuTest.rand(Encryption.class)).use(Use.ENCRYPT).ops(Operation.ENCRYPT)
					: WebKey.builder(alg).ephemeral(alg).use(alg.use).ops(alg.keyOps)).build();

			final var bb = CryptJsonAdapters.builder();
			bo.append(bb);
			final var b = bb.build();

			assertNotEquals(ao, null);
			assertNotEquals(ao.hashCode(), bo.hashCode());

			try (final var mockWebKey = mockStatic(WebKey.class, CALLS_REAL_METHODS)) {
				mockWebKey.when(() -> WebKey.verify(any())).thenReturn(null);
				assertFalse(ao.represents(
						(Jwk) WebKey.builder(alg).use(alg.use == Use.ENCRYPT ? Use.SIGN : Use.ENCRYPT).build()));
			}
			assertFalse(((Jwk) WebKey.builder(alg).keyId(IdGenerator.generateId()).build())
					.represents((Jwk) WebKey.builder(alg).keyId(IdGenerator.generateId()).build()));

			final var altRsa = (Jwk) WebKey.ephemeral(Algorithm.RSA_OAEP);
			final var altEc = (Jwk) WebKey.ephemeral(Algorithm.ES384);
			for (var i = 1; i < 16; i++)
				for (var j = 1; j < 16; j++)
					if (i != j) {
						final var differentType = ((Supplier<Type>) () -> {
							Type t;
							do
								t = IuTest.rand(Type.class);
							while (t.equals(type));
							return t;
						}).get();

						final Jwk keyWithDifferentType;
						switch (differentType) {
						case EC_P256:
						case EC_P384:
						case EC_P521:
							keyWithDifferentType = altRsa;
							break;
						case RSA:
						case RSASSA_PSS:
						case RAW:
						default:
							keyWithDifferentType = altEc;
							break;
						}
						assertNotEquals(ao, keyWithDifferentType);
						assertNotEquals(keyWithDifferentType, ao);
						assertNotEquals(bo, keyWithDifferentType);
						assertNotEquals(keyWithDifferentType, bo);
						assertFalse(ao.represents(keyWithDifferentType));
						assertFalse(bo.represents(keyWithDifferentType));

						final var ai = CryptJsonAdapters.builder();
						ai.put("kty", type.kty);
						ai.put("crv", type.crv);
						if ((i & 1) == 1)
							ai.put("use", a.get("use", Use.class));
						if ((i & 2) == 2)
							ai.put("key_ops", a.get("key_ops", Operation[].class));
						if ((i & 4) == 4) {
							ai.put("k", a.get("k", byte[].class));
							ai.put("n", a.get("n", BigInteger.class));
							ai.put("e", a.get("e", BigInteger.class));
							ai.put("d", a.get("d", byte[].class));
							ai.put("p", a.get("p", BigInteger.class));
							ai.put("q", a.get("q", BigInteger.class));
							ai.put("dp", a.get("dp", BigInteger.class));
							ai.put("dq", a.get("dq", BigInteger.class));
							ai.put("qi", a.get("qi", BigInteger.class));
						}
						if ((i & 8) == 8) {
							if ((i & 4) != 4) {
								ai.put("n", a.get("n", BigInteger.class));
								ai.put("e", a.get("e", BigInteger.class));
							}
							ai.put("x", a.get("x", byte[].class));
							ai.put("y", a.get("y", BigInteger.class));
						}
						final Jwk ac;
						try {
							ac = new Jwk(ai.build());
						} catch (IllegalArgumentException e) {
							continue;
						}

						final var bj = CryptJsonAdapters.builder();
						bj.put("kty", type.kty);
						bj.put("crv", type.crv);
						if ((j & 1) == 1)
							bj.put("use", b.get("use", Use.class));
						if ((j & 2) == 2)
							bj.put("key_ops", b.get("key_ops", Operation[].class));
						if ((j & 4) == 4) {
							bj.put("k", b.get("k", byte[].class));
							bj.put("n", b.get("n", BigInteger.class));
							bj.put("e", b.get("e", BigInteger.class));
							bj.put("d", b.get("d", byte[].class));
							bj.put("p", b.get("p", BigInteger.class));
							bj.put("q", b.get("q", BigInteger.class));
							bj.put("dp", b.get("dp", BigInteger.class));
							bj.put("dq", b.get("dq", BigInteger.class));
							bj.put("qi", b.get("qi", BigInteger.class));
						}
						if ((j & 8) == 8) {
							bj.put("x", b.get("x", byte[].class));
							bj.put("y", b.get("y", BigInteger.class));
							if ((j & 4) != 4) {
								bj.put("n", b.get("n", BigInteger.class));
								bj.put("e", b.get("e", BigInteger.class));
							}
						}

						final Jwk bc;
						try {
							bc = new Jwk(bj.build());
						} catch (IllegalArgumentException e) {
							continue;
						}

						assertEquals(ac, CryptJsonAdapters.JSONB.fromJson(ac.toString(), WebKey.class));
						assertEquals(bc, CryptJsonAdapters.JSONB.fromJson(bc.toString(), WebKey.class));
						assertEquals(ac.equals(bc), bc.equals(ac));
						assertTrue(ac.represents(ao));
						assertTrue(bc.represents(bo), bc + " " + bo);
						assertEquals(ac.represents(bc), bc.represents(ac));
					}
		}
	}

	@Test
	public void testEphemerals() throws IOException {
		assertThrows(UnsupportedOperationException.class, () -> WebKey.ephemeral(Algorithm.DIRECT));
		for (int i = 0; i < 4; i++)
			for (Algorithm algorithm : Algorithm.values()) {
				if (algorithm.equals(Algorithm.DIRECT))
					for (Encryption encryption : Encryption.values())
						assertEphemeral((Jwk) WebKey.builder(Type.RAW).keyId(IdGenerator.generateId())
								.ephemeral(encryption).build());
				else
					for (Type type : algorithm.type)
						assertEphemeral((Jwk) WebKey.builder(type).keyId(IdGenerator.generateId()).ephemeral(algorithm)
								.build());
			}
	}

	@Test
	public void testEphemeralED() throws IOException {
		final var jwk = (Jwk) WebKey.builder(Type.ED25519).keyId(IdGenerator.generateId()).ephemeral().build();
		assertEphemeral(jwk);
	}

	@Test
	public void testEphemeralRSA() throws IOException {
		final var jwk = (Jwk) WebKey.builder(Type.RSA).keyId(IdGenerator.generateId()).ephemeral(3072).build();
		assertEphemeral(jwk);
		assertEquals(3072, ((RSAPublicKey) jwk.getPublicKey()).getModulus().bitLength());
	}

	@Test
	public void testEphemeralIgnoreSize() throws IOException {
		final var jwk = (Jwk) WebKey.builder(Type.X448).keyId(IdGenerator.generateId()).algorithm(Algorithm.ECDH_ES)
				.ephemeral(0).build();
		assertEphemeral(jwk);
	}

	@Test
	public void testRFC8037_A_1_2() {
		final var jwk = WebKey.parse("{\"kty\":\"OKP\",\"crv\":\"Ed25519\",\n"
				+ "   \"d\":\"nWGxne_9WmC6hEr0kuwsxERJxWl7MmkZcDusAxyuf2A\",\n"
				+ "   \"x\":\"11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo\"}");
		assertEquals("{\"kty\":\"OKP\",\"crv\":\"Ed25519\",\"x\":\"11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo\"}",
				jwk.wellKnown().toString());

		assertArrayEquals(
				new byte[] { (byte) 0x9d, (byte) 0x61, (byte) 0xb1, (byte) 0x9d, (byte) 0xef, (byte) 0xfd, (byte) 0x5a,
						(byte) 0x60, (byte) 0xba, (byte) 0x84, (byte) 0x4a, (byte) 0xf4, (byte) 0x92, (byte) 0xec,
						(byte) 0x2c, (byte) 0xc4, (byte) 0x44, (byte) 0x49, (byte) 0xc5, (byte) 0x69, (byte) 0x7b,
						(byte) 0x32, (byte) 0x69, (byte) 0x19, (byte) 0x70, (byte) 0x3b, (byte) 0xac, (byte) 0x03,
						(byte) 0x1c, (byte) 0xae, (byte) 0x7f, (byte) 0x60 },
				((EdECPrivateKey) jwk.getPrivateKey()).getBytes().get());

		final var yint = ((EdECPublicKey) jwk.getPublicKey()).getPoint().getY();
		final var y = EncodingUtils.reverse(UnsignedBigInteger.bigInt(yint));
		assertArrayEquals(new byte[] { (byte) 0xd7, (byte) 0x5a, (byte) 0x98, (byte) 0x01, (byte) 0x82, (byte) 0xb1,
				(byte) 0x0a, (byte) 0xb7, (byte) 0xd5, (byte) 0x4b, (byte) 0xfe, (byte) 0xd3, (byte) 0xc9, (byte) 0x64,
				(byte) 0x07, (byte) 0x3a, (byte) 0x0e, (byte) 0xe1, (byte) 0x72, (byte) 0xf3, (byte) 0xda, (byte) 0xa6,
				(byte) 0x23, (byte) 0x25, (byte) 0xaf, (byte) 0x02, (byte) 0x1a, (byte) 0x68, (byte) 0xf7, (byte) 0x07,
				(byte) 0x51, (byte) 0x1a }, y);
	}

	@Test
	public void testJceBuilder() {
		KeyPair pair;

		pair = EphemeralKeys.ec(WebKey.algorithmParams(Type.X448.crv));
		WebKey.builder(pair.getPrivate()).key(pair).build();
		WebKey.builder(pair.getPublic()).key(pair).build();

		pair = EphemeralKeys.rsa("RSA", 2048);
		WebKey.builder(pair.getPrivate()).key(pair).build();
		WebKey.builder(pair.getPublic()).key(pair).build();

		final var key = new SecretKeySpec(EphemeralKeys.contentEncryptionKey(256), "AES");
		WebKey.builder(key).build();
	}

	@Test
	public void testWellKnownOps() {
		final var key = (Jwk) WebKey.builder(Algorithm.ES384).ephemeral().ops(Operation.SIGN).build().wellKnown();
		assertSame(key, key.wellKnown());
		final var key2 = (Jwk) WebKey.builder(Algorithm.ES384).ephemeral().ops(Operation.VERIFY).build().wellKnown();
		assertNotEquals(key, key2);
		assertFalse(key.represents(key2));
	}

	@Test
	public void testReadJwksThrowsInitialLookupFailure() throws IOException {
		final var uri = URI.create("https://example.test/jwks/" + IdGenerator.generateId());
		final var failure = new IllegalStateException("JWKS unavailable");
		try (final var mockIuHttp = mockStatic(IuHttp.class)) {
			mockIuHttp.when(() -> IuHttp.get(uri, IuHttp.READ_STREAM)).thenThrow(failure);
			assertSame(failure, assertThrows(IllegalStateException.class, () -> Jwk.readJwks(uri)));
		}
	}

	@Test
	public void testReadJwksRetainsCachedKeysAfterRefreshFailure() throws Exception {
		final var uri = URI.create("https://example.test/jwks/" + IdGenerator.generateId());
		final var key = (Jwk) WebKey.ephemeral(Algorithm.ES256);

		final var out = new ByteArrayOutputStream();
		Jwk.writeJwks(IuIterable.iter(key), out);
		final var response = new ByteArrayInputStream(out.toByteArray());

		try (final var mockIuHttp = mockStatic(IuHttp.class)) {
			mockIuHttp.when(() -> IuHttp.get(uri, IuHttp.READ_STREAM)).thenReturn(response)
					.thenThrow(new IllegalStateException("JWKS unavailable"));
			assertEquals(key, Jwk.readJwks(uri).iterator().next());

			final var cache = Jwk.class.getDeclaredField("JWKS_CACHE");
			cache.setAccessible(true);
			final var cached = ((Map<?, ?>) cache.get(null)).get(uri);
			final var lastUpdate = cached.getClass().getDeclaredField("lastUpdate");
			lastUpdate.setAccessible(true);
			lastUpdate.set(cached, Instant.now().minus(Duration.ofMinutes(16L)));

			IuTestLogger.expect(Jwk.class.getName(), Level.INFO,
					"JWKS lookup failure " + uri + "; using last good version", IllegalStateException.class);
			assertEquals(key, Jwk.readJwks(uri).iterator().next());
		}
	}

	private void assertEphemeral(Jwk jwk) throws IOException {
		assertEquals(jwk, CryptJsonAdapters.JSONB.fromJson(jwk.toString(), WebKey.class));

		final var wellKnown = jwk.wellKnown();
		assertNull(wellKnown.getKey());
		assertNull(wellKnown.getPrivateKey());
		assertEquals(wellKnown.getPublicKey(), WebKey.verify(jwk));
		assertArrayEquals(wellKnown.getCertificateChain(), WebCertificateReference.verify(jwk));

		final var out = new ByteArrayOutputStream();
		Jwk.writeJwks(IuIterable.iter(jwk), out);
		final var jwksText = out.toString();

		final var fromInput = Jwk.readJwks(new ByteArrayInputStream(IuText.utf8(jwksText)));
		final var fromParse = Jwk.parseJwks(jwksText);
		assertTrue(IuIterable.remaindersAreEqual(fromInput.iterator(), fromParse.iterator()));

		out.reset();
		Jwk.writeJwks(fromInput, out);
		assertEquals(jwksText, IuText.utf8(out.toByteArray()));

		final var jwks = mock(URI.class);
		try (final var mockIuHttp = mockStatic(IuHttp.class)) {
			mockIuHttp.when(() -> IuHttp.get(jwks, IuHttp.READ_STREAM))
					.thenReturn(new ByteArrayInputStream(out.toByteArray()));
			final var fromJwks = Jwk.readJwks(jwks).iterator().next();
			assertEquals(jwk, fromJwks);
			assertEquals(fromJwks, Jwk.readJwks(jwks).iterator().next());
		}
	}

}
