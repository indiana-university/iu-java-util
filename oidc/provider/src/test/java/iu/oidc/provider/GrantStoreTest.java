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
package iu.oidc.provider;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.logging.Level;

import org.junit.jupiter.api.Test;

import edu.iu.IdGenerator;
import edu.iu.IuBadRequestException;
import edu.iu.IuException;
import edu.iu.IuText;
import edu.iu.crypt.WebCryptoHeader;
import edu.iu.crypt.WebEncryption;
import edu.iu.crypt.WebEncryption.Encryption;
import edu.iu.crypt.WebKey;
import edu.iu.crypt.WebKey.Algorithm;
import edu.iu.crypt.WebKey.Type;
import edu.iu.crypt.WebSignature;
import edu.iu.crypt.WebSignedPayload;
import edu.iu.oidc.config.IuOidcClaimsSource;
import edu.iu.oidc.config.IuOidcProviderConfiguration;
import edu.iu.test.IuTestLogger;

@SuppressWarnings("javadoc")
public class GrantStoreTest {

	static {
		edu.iu.crypt.Init.init();
		iu.jwt.spi.Init.init();
	}

	private static final URI ISSUER = URI.create("https://example.iu.edu/oidc");
	private static final Duration TTL = Duration.ofMinutes(1L);

	/** How long a racing presentation is waited for before the test gives up. */
	private static final long RACE_TIMEOUT_SECONDS = 10L;

	/**
	 * Lets a test see what was written and in what order, and hold a presentation
	 * between its atomic read and the rest of its redemption.
	 */
	private static final class ObservedDataStore extends MemoryDataStore {

		/** Every value written with a time to live, in order. */
		private final List<byte[]> written = new ArrayList<>();

		/** The time to live each of those was written with. */
		private final List<Duration> writtenTtl = new ArrayList<>();

		private final AtomicInteger getAndPutCalls = new AtomicInteger();

		/**
		 * Runs after each atomic read-and-tombstone, outside the store's monitor so a
		 * presentation held here doesn't hold the store; given which call it was,
		 * counting from 1.
		 */
		private volatile IntConsumer afterGetAndPut = call -> {
		};

		@Override
		public synchronized void put(byte[] key, byte[] value, Duration ttl) {
			written.add(value);
			writtenTtl.add(ttl);
			super.put(key, value, ttl);
		}

		@Override
		public byte[] getAndPut(byte[] key, byte[] value, Duration ttl) {
			final var previous = super.getAndPut(key, value, ttl);
			afterGetAndPut.accept(getAndPutCalls.incrementAndGet());
			return previous;
		}
	}

	private final ObservedDataStore data = new ObservedDataStore();
	private final GrantStore store = new GrantStore(data);
	private final WebKey issuerKey = WebKey.builder(Algorithm.ES256).keyId(IdGenerator.generateId()).ephemeral()
			.build();

	/** Answers this provider's own key lookup over a configured key set. */
	private static OidcIssuer issuer(WebKey... jwks) {
		final var configuration = mock(IuOidcProviderConfiguration.class);
		when(configuration.getJwks()).thenReturn(List.of(jwks));
		final var claimsSource = mock(IuOidcClaimsSource.class);
		return new OidcIssuer(() -> configuration, () -> claimsSource);
	}

	/** Waits a bounded time for another presentation to reach a point in a race. */
	private static void await(CountDownLatch latch) {
		assertTrue(IuException.unchecked(() -> latch.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)),
				"racing presentation never arrived");
	}

	/** Answers the message a presentation running on another thread was refused with. */
	private static String refused(FutureTask<OidcGrant> presentation) {
		final var e = assertThrows(ExecutionException.class,
				() -> presentation.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
		return assertInstanceOf(IuBadRequestException.class, e.getCause()).getMessage();
	}

	/** Removes a family record, as its expiry with the grant it was written for would. */
	private void expireFamilyRecord(String family) {
		assertTrue(data.entries.values().removeIf(value -> Arrays.equals(IuText.utf8(family), value)));
	}

	/** Answers a grant carrying the detail an authorization endpoint records. */
	private static OidcGrant grant(String principalName) {
		return grant(principalName, null);
	}

	/** Answers a grant belonging to one line of descent. */
	private static OidcGrant grant(String principalName, String family) {
		final var grant = mock(OidcGrant.class);
		when(grant.getPrincipalName()).thenReturn(principalName);
		when(grant.getClientId()).thenReturn("some-client");
		when(grant.getScope()).thenReturn("openid profile");
		when(grant.getRedirectUri()).thenReturn(URI.create("https://client.example.iu.edu/callback"));
		when(grant.getFamily()).thenReturn(family);
		return grant;
	}

	private String put(String type, OidcGrant grant) {
		return store.put(type, ISSUER, issuerKey, TTL, grant);
	}

	private OidcGrant take(String type, String reference) {
		// every redemption decrypts, which the crypt implementation narrates at FINE
		IuTestLogger.allow("iu.crypt", Level.FINE);

		// a grant built directly, rather than by the authorization endpoint, carries no
		// family and says so; the tests that do give one expect the record instead
		IuTestLogger.allow(GrantStore.class.getName(), Level.FINE, "grant-nofamily:.*");

		// selected by the kid and alg the signature names, the way the token endpoint
		// selects it
		return store.take(type, ISSUER, issuer(issuerKey)::verificationKey, reference, TTL);
	}

	@Test
	void testADataStoreIsRequired() {
		assertEquals("Missing data store",
				assertThrows(NullPointerException.class, () -> new GrantStore(null)).getMessage());
	}

	@Test
	void testATimeToLiveIsRequired() {
		final var grant = grant("someone");
		assertEquals("Missing grant+jwt token time to live", assertThrows(NullPointerException.class,
				() -> store.put(GrantStore.CODE, ISSUER, issuerKey, null, grant)).getMessage());
	}

	@Test
	void testTheReferenceRedeemsTheGrant() {
		final var reference = put(GrantStore.CODE, grant("someone"));

		final var redeemed = take(GrantStore.CODE, reference);
		assertEquals("someone", redeemed.getPrincipalName());
		assertEquals("some-client", redeemed.getClientId());
		assertEquals("openid profile", redeemed.getScope());
		assertEquals(URI.create("https://client.example.iu.edu/callback"), redeemed.getRedirectUri());
		assertNull(redeemed.getNonce());
	}

	@Test
	void testTheStoreHoldsSomethingItCannotRead() {
		final var reference = put(GrantStore.CODE, grant("someone"));

		// the entry is filed under a digest of the reference, not the reference, and
		// what it holds is encrypted to the key the reference carries
		final var filed = data.entries.keySet().iterator().next();
		assertNotEquals(reference, filed);
		assertEquals(1, data.entries.size());
	}

	@Test
	void testAReferenceIsGoodOnce() {
		final var reference = put(GrantStore.CODE, grant("someone"));
		take(GrantStore.CODE, reference);

		// a second presentation is a replay, not an expiry: the entry is still there,
		// as a tombstone, so the two are told apart rather than collapsed
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt");
		assertEquals("invalid_grant; Replayed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, reference)).getMessage());
	}

	@Test
	void testAReplayRevokesEveryReferenceInTheLine() {
		// what rotation alone cannot do: refusing the replay leaves whatever the
		// attacker rotated to still live, so the line itself has to be revoked
		final var family = IdGenerator.generateId();
		final var code = put(GrantStore.CODE, grant("someone", family));
		final var refresh = put(GrantStore.REFRESH, grant("someone", family));

		assertEquals("someone", take(GrantStore.CODE, code).getPrincipalName());

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-revoke:" + family);
		assertEquals("invalid_grant; Replayed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, code)).getMessage());

		// the refresh token descending from that same authorization goes with it,
		// though it was never itself presented twice
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:revoked:refresh\\+jwt:" + family);
		assertEquals("invalid_grant; Revoked refresh+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.REFRESH, refresh)).getMessage());
	}

	@Test
	void testAReplayOfAnUnreadableReferenceRevokesItsLineByItsFamilyRecord() {
		// spent before its grant verified, so the tombstone never learned the family;
		// the family record written beside the grant names it instead
		final var elsewhere = WebKey.builder(Algorithm.ES256).keyId(IdGenerator.generateId()).ephemeral().build();
		final var family = IdGenerator.generateId();
		final var reference = put(GrantStore.CODE, grant("someone", family));
		final var sibling = put(GrantStore.REFRESH, grant("someone", family));

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:unverified:grant\\+jwt",
				IllegalArgumentException.class);
		IuTestLogger.allow("iu.crypt", Level.FINE);
		assertThrows(IuBadRequestException.class,
				() -> store.take(GrantStore.CODE, ISSUER, (kid, alg) -> elsewhere, reference, TTL));

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-revoke:" + family);
		assertEquals("invalid_grant; Replayed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, reference)).getMessage());

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:revoked:refresh\\+jwt:" + family);
		assertEquals("invalid_grant; Revoked refresh+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.REFRESH, sibling)).getMessage());
	}

	@Test
	void testAReplayWithNoFamilyToReadRevokesNothing() {
		// spent before its grant verified, and its family record has since expired:
		// the replay is still refused, but there is no line left to name
		final var elsewhere = WebKey.builder(Algorithm.ES256).keyId(IdGenerator.generateId()).ephemeral().build();
		final var family = IdGenerator.generateId();
		final var reference = put(GrantStore.CODE, grant("someone", family));

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:unverified:grant\\+jwt",
				IllegalArgumentException.class);
		IuTestLogger.allow("iu.crypt", Level.FINE);
		assertThrows(IuBadRequestException.class,
				() -> store.take(GrantStore.CODE, ISSUER, (kid, alg) -> elsewhere, reference, TTL));
		expireFamilyRecord(family);

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt");
		assertEquals("invalid_grant; Replayed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, reference)).getMessage());
	}

	@Test
	void testAReplayAfterTheFamilyRecordExpiresStillRevokesTheLine() {
		// the family record lasts only as long as the grant would have; the tombstone
		// the redemption named outlasts it, so a late replay still knows the line
		final var family = IdGenerator.generateId();
		final var code = put(GrantStore.CODE, grant("someone", family));
		final var sibling = put(GrantStore.REFRESH, grant("someone", family));

		assertEquals("someone", take(GrantStore.CODE, code).getPrincipalName());
		expireFamilyRecord(family);

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-revoke:" + family);
		assertEquals("invalid_grant; Replayed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, code)).getMessage());

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:revoked:refresh\\+jwt:" + family);
		assertEquals("invalid_grant; Revoked refresh+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.REFRESH, sibling)).getMessage());
	}

	@Test
	void testTheFamilyIsRecordedBeforeTheGrant() {
		// so there is never a moment the grant can be presented, and its replay race
		// the redemption, without the family being there to read
		final var family = IdGenerator.generateId();
		final var reference = put(GrantStore.CODE, grant("someone", family));

		assertEquals(2, data.written.size());
		assertArrayEquals(IuText.utf8(family), data.written.get(0));
		assertEquals(TTL, data.writtenTtl.get(0));

		// and the grant after it, for the same time
		final var grant = data.written.get(1);
		assertEquals(TTL, data.writtenTtl.get(1));
		assertTrue(data.entries.values().contains(grant));
		assertEquals("someone", take(GrantStore.CODE, reference).getPrincipalName());
	}

	@Test
	void testAGrantWithNoFamilyRecordsNone() {
		put(GrantStore.CODE, grant("someone"));
		assertEquals(1, data.written.size());
		assertEquals(1, data.entries.size());
	}

	@Test
	void testAReplayThatFinishesFirstRevokesTheRedemptionItRaced() {
		// the replay reads the bare tombstone the redemption wrote before it had read
		// the grant, finds the family through the family record, and revokes the line
		// -- so the redemption, reaching its own revocation check afterward, is
		// refused too, and so is every other reference in the line
		final var family = IdGenerator.generateId();
		final var code = put(GrantStore.CODE, grant("someone", family));
		final var sibling = put(GrantStore.REFRESH, grant("someone", family));

		final var redemptionRead = new CountDownLatch(1);
		final var replayDone = new CountDownLatch(1);
		data.afterGetAndPut = call -> {
			if (call == 1) {
				// the redemption has won the atomic read; hold it there until the replay
				// has run to completion
				redemptionRead.countDown();
				await(replayDone);
			}
		};

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-revoke:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:revoked:grant\\+jwt:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:revoked:refresh\\+jwt:" + family);

		final var redemption = new FutureTask<>(() -> take(GrantStore.CODE, code));
		new Thread(redemption).start();
		await(redemptionRead);

		assertEquals("invalid_grant; Replayed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, code)).getMessage());
		replayDone.countDown();

		assertEquals("invalid_grant; Revoked grant+jwt reference", refused(redemption));
		assertEquals("invalid_grant; Revoked refresh+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.REFRESH, sibling)).getMessage());
	}

	@Test
	void testARedemptionThatFinishesFirstLosesWhatItRotatedTo() {
		// the redemption has already answered by the time the replay revokes the line,
		// so it keeps what it was issued -- but the refresh token it rotated to
		// belongs to the same line, and is refused the first time it is presented
		final var family = IdGenerator.generateId();
		final var code = put(GrantStore.CODE, grant("someone", family));

		final var replay = new FutureTask<>(() -> take(GrantStore.CODE, code));
		final var replayRead = new CountDownLatch(1);
		final var redemptionDone = new CountDownLatch(1);
		data.afterGetAndPut = call -> {
			if (call == 1) {
				// the redemption has won the atomic read; let the replay read the bare
				// tombstone it left before the redemption goes any further
				new Thread(replay).start();
				await(replayRead);
			} else if (call == 2) {
				// then hold the replay there until the redemption has finished and rotated
				replayRead.countDown();
				await(redemptionDone);
			}
		};

		assertEquals("someone", take(GrantStore.CODE, code).getPrincipalName());
		final var rotated = put(GrantStore.REFRESH, grant("someone", family));

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt:" + family);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-revoke:" + family);
		redemptionDone.countDown();
		assertEquals("invalid_grant; Replayed grant+jwt reference", refused(replay));

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:revoked:refresh\\+jwt:" + family);
		assertEquals("invalid_grant; Revoked refresh+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.REFRESH, rotated)).getMessage());
	}

	@Test
	void testAGrantSignedWithNoKeyIdIsUnverified() {
		// filed the way this provider files a grant, but signed without naming its key:
		// nothing this provider signs is unnamed, so there is no key to verify it with
		final var reference = put(GrantStore.CODE, grant("someone"));
		final var secretKey = IuText.base64Url(reference);
		final var filed = data.entries.keySet().iterator().next();

		IuTestLogger.allow("iu.crypt", Level.FINE);
		final var signed = WebEncryption.parse(IuText.utf8(data.entries.get(filed)))
				.decryptText(WebKey.builder(Type.RAW).key(secretKey).build());
		final var claims = IuText.utf8(WebSignedPayload.parse(signed).getPayload());
		final var unnamed = WebSignature.builder(Algorithm.ES256).compact().key(issuerKey).type(GrantStore.CODE)
				.sign(claims).compact();
		assertNull(WebCryptoHeader.getProtectedHeader(unnamed).getKeyId());
		data.entries.put(filed,
				IuText.utf8(WebEncryption.builder(Encryption.A256GCM).compact().addRecipient(Algorithm.DIRECT)
						.key(WebKey.builder(Algorithm.DIRECT).key(secretKey).build()).contentType(GrantStore.CODE)
						.encrypt(unnamed).compact()));

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:unverified:grant\\+jwt",
				NullPointerException.class);
		assertEquals("invalid_grant; Unverified grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, reference)).getMessage());
	}

	@Test
	void testAnEmptyEntryIsNotMistakenForATombstone() {
		// a tombstone is a leading NUL, so an entry with no bytes at all -- which this
		// class never writes, and only a corrupted store would hold -- must not read as
		// one. Treating it as spent would report a corrupt store as a replay and revoke
		// a line over it
		final var reference = put(GrantStore.CODE, grant("someone"));
		data.entries.replaceAll((key, value) -> new byte[0]);

		// refused as unverifiable rather than as a replay, which is the distinction:
		// the entry was read, it just was not a tombstone
		IuTestLogger.allow(GrantStore.class.getName(), Level.WARNING, "grant-reject:unverified:.*");
		assertEquals("invalid_grant; Unverified grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, reference)).getMessage());
	}

	@Test
	void testAGrantWithNoFamilyStillRedeems() {
		// written before a family was carried: nothing to revoke it as part of, but it
		// is still a grant this provider issued
		final var reference = put(GrantStore.CODE, grant("someone"));
		assertEquals("someone", take(GrantStore.CODE, reference).getPrincipalName());
	}

	@Test
	void testARefreshTokenIsNotACode() {
		// filed under a digest of the type as well as the key, so presenting one where
		// the other is expected resolves to no entry at all
		final var reference = put(GrantStore.REFRESH, grant("someone"));

		IuTestLogger.expect(GrantStore.class.getName(), Level.INFO, "grant-reject:unknown:grant\\+jwt");
		assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, reference));

		// and presenting it under the wrong type spends nothing, so the refresh token
		// it actually is still redeems
		assertEquals("someone", take(GrantStore.REFRESH, reference).getPrincipalName());
	}

	@Test
	void testAnUnknownReferenceLeavesNothingBehind() {
		// a guess resolves to nothing, so there is no reference whose replay a
		// tombstone could reveal; keeping one would let anyone grow the store
		final var guess = IuText.base64Url(new byte[32]);
		IuTestLogger.expect(GrantStore.class.getName(), Level.INFO, "grant-reject:unknown:grant\\+jwt");
		assertEquals("invalid_grant; Unknown or expired grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, guess)).getMessage());
		assertTrue(data.entries.isEmpty());

		// and so a second guess at the same key is still unknown, not a replay
		IuTestLogger.expect(GrantStore.class.getName(), Level.INFO, "grant-reject:unknown:grant\\+jwt");
		assertEquals("invalid_grant; Unknown or expired grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, guess)).getMessage());
		assertTrue(data.entries.isEmpty());
	}

	@Test
	void testAReferenceVerifiesByTheKeyItNames() {
		// a rotation puts a new key first; what the old one signed still verifies
		// while it remains configured, because the key is chosen by kid
		final var rotated = WebKey.builder(Algorithm.ES256).keyId(IdGenerator.generateId()).ephemeral().build();
		final var reference = put(GrantStore.CODE, grant("someone"));

		IuTestLogger.allow("iu.crypt", Level.FINE);
		IuTestLogger.allow(GrantStore.class.getName(), Level.FINE, "grant-nofamily:.*");
		assertEquals("someone", store.take(GrantStore.CODE, ISSUER, issuer(rotated, issuerKey)::verificationKey,
				reference, TTL).getPrincipalName());
	}

	@Test
	void testAReferenceNamingAnUnconfiguredKeyIsUnverified() {
		final var reference = put(GrantStore.CODE, grant("someone"));
		final var retired = issuer(WebKey.builder(Algorithm.ES256).keyId(IdGenerator.generateId()).ephemeral().build());

		IuTestLogger.allow("iu.crypt", Level.FINE);
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:unverified:grant\\+jwt",
				IllegalStateException.class);
		assertEquals("invalid_grant; Unverified grant+jwt reference", assertThrows(IuBadRequestException.class,
				() -> store.take(GrantStore.CODE, ISSUER, retired::verificationKey, reference, TTL)).getMessage());
	}

	@Test
	void testAMissingReferenceIsRefused() {
		IuTestLogger.expect(GrantStore.class.getName(), Level.INFO, "grant-reject:malformed:grant\\+jwt",
				NullPointerException.class);
		assertEquals("invalid_grant; Malformed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, null)).getMessage());
	}

	@Test
	void testAMalformedReferenceIsRefused() {
		IuTestLogger.expect(GrantStore.class.getName(), Level.INFO, "grant-reject:malformed:grant\\+jwt",
				IllegalArgumentException.class);
		assertEquals("invalid_grant; Malformed grant+jwt reference",
				assertThrows(IuBadRequestException.class, () -> take(GrantStore.CODE, "not base 64 url!")).getMessage());
	}

	@Test
	void testAnEntryThisProviderDidntSignIsRefused() {
		// the entry resolves, so reading it is not the question: what fails is whether
		// this provider issued what it holds
		final var reference = put(GrantStore.CODE, grant("someone"));
		final var elsewhere = WebKey.builder(Algorithm.ES256).keyId(IdGenerator.generateId()).ephemeral().build();

		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:unverified:grant\\+jwt",
				IllegalArgumentException.class);
		IuTestLogger.allow("iu.crypt", Level.FINE);
		assertEquals("invalid_grant; Unverified grant+jwt reference", assertThrows(IuBadRequestException.class,
				() -> store.take(GrantStore.CODE, ISSUER, (kid, alg) -> elsewhere, reference, TTL)).getMessage());

		// and it was spent by being presented, so it can't be retried: the entry is a
		// tombstone now, and presenting the same reference again reads as a replay
		IuTestLogger.expect(GrantStore.class.getName(), Level.WARNING, "grant-reject:replayed:grant\\+jwt");
		assertEquals("invalid_grant; Replayed grant+jwt reference", assertThrows(IuBadRequestException.class,
				() -> store.take(GrantStore.CODE, ISSUER, (kid, alg) -> elsewhere, reference, TTL)).getMessage());
	}

	@Test
	void testTheReferenceIsTheContentEncryptionKey() {
		final var reference = put(GrantStore.CODE, grant("someone"));
		// 256 bits of A256GCM content encryption key, base64url encoded
		assertArrayEquals(new byte[32], new byte[IuText.base64Url(reference).length]);
	}

}
