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

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import edu.iu.crypt.WebKey;
import edu.iu.crypt.WebKey.Algorithm;
import edu.iu.crypt.WebKey.Use;
import edu.iu.oidc.config.IuOidcClaimsSource;
import edu.iu.oidc.config.IuOidcProviderConfiguration;

/**
 * This provider's own identity: what it publishes as its issuer, and the keys
 * it signs with.
 *
 * <p>
 * Every endpoint reads configuration through one of these rather than holding a
 * configuration of its own, so they cannot disagree about who this provider is.
 * The configuration arrives as a {@link Supplier} and is read on every call, so
 * a change takes effect on the next request rather than the next deployment
 * &mdash; a supplier over a caching configuration source is what bounds how
 * often that read actually costs anything.
 * </p>
 *
 * <h2>Selecting a key</h2>
 *
 * <p>
 * A signing algorithm selects the key, and the key then determines how what it
 * signs is signed. The two are not the same step: a client endpoint registers
 * the algorithm an ID token issued to it must be signed with, which is what
 * {@link #issuerKey(Algorithm)} answers a key for, while
 * {@link OidcJose#sign(String, String, WebKey) signing} reads the algorithm
 * back off the key it was handed. Keeping selection here means nothing is ever
 * signed with an algorithm no published key could verify.
 * </p>
 *
 * <h2>Every key is named</h2>
 *
 * <p>
 * Every configured key carries a {@code kid}, unique across the whole key set
 * &mdash; signing and encryption keys alike &mdash; and every signature this
 * provider makes names the key that made it. OpenID Connect Core 1.0 &sect;10.1
 * requires a {@code kid} in the JOSE header whenever a JWK Set holds more than
 * one key, and a key set has to grow to two keys to be rotated at all, so the
 * requirement is applied from the first key rather than discovered at the first
 * rotation. The key set is checked wherever it is read &mdash; selecting a key
 * to sign with, resolving one to verify with, and publishing the set &mdash;
 * and a key without a {@code kid}, or one sharing another's, is a configuration
 * fault named by its position in the set.
 * </p>
 *
 * <p>
 * Verification resolves a key by exact {@code kid} and never falls back to a
 * default: what names no key, or names one that cannot sign with the algorithm
 * its header declares, does not verify. That is what makes rotation safe &mdash;
 * add the new key with a distinct {@code kid} ahead of the old one, and keep the
 * old one configured until everything it signed that is still outstanding has
 * expired.
 * </p>
 */
public class OidcIssuer {

	private final Supplier<IuOidcProviderConfiguration> configuration;
	private final Supplier<IuOidcClaimsSource> claimsSource;

	/**
	 * Binds a provider to its configuration and its claims source.
	 *
	 * @param configuration supplies this provider's configuration, read afresh on
	 *                      each use
	 * @param claimsSource  supplies the deployment's claims source, read only
	 *                      where the discovery document names the claims a scope of
	 *                      the deployment's own releases. A deployment that defines
	 *                      no scopes of its own never has this called, so one with
	 *                      nothing to bind may supply the default that refuses
	 */
	public OidcIssuer(Supplier<IuOidcProviderConfiguration> configuration,
			Supplier<IuOidcClaimsSource> claimsSource) {
		this.configuration = Objects.requireNonNull(configuration, "Missing provider configuration");
		this.claimsSource = Objects.requireNonNull(claimsSource, "Missing claims source");
	}

	/**
	 * Reads this provider's configuration.
	 *
	 * @return {@link IuOidcProviderConfiguration}
	 * @throws NullPointerException if the supplier answers nothing
	 */
	public IuOidcProviderConfiguration configuration() {
		return Objects.requireNonNull(configuration.get(), "Missing provider configuration");
	}

	/**
	 * Reads this provider's discovery metadata, with the endpoints and signing
	 * algorithms it determines for itself in place of anything configured for them.
	 *
	 * @return {@link OidcProviderMetadata}
	 */
	public OidcProviderMetadata metadata() {
		return new OidcProviderMetadata(configuration(), claimsSource);
	}

	/**
	 * Names this deployment's issuer identifier.
	 *
	 * @return issuer URI
	 * @throws NullPointerException if the configured metadata declares no issuer
	 */
	public URI issuer() {
		return Objects.requireNonNull(metadata().getIssuer(), "Missing issuer");
	}

	/**
	 * Names one of this provider's own endpoints.
	 *
	 * <p>
	 * Built from the issuer by the same rule the discovery document advertises
	 * endpoints with, so the URI a relying party discovers and the URI this
	 * provider acts on are the same.
	 * </p>
	 *
	 * @param path endpoint path, or the empty string for the issuer itself
	 * @return endpoint URI
	 * @throws NullPointerException if the configured metadata declares no issuer
	 */
	public URI endpointUri(String path) {
		return OidcProviderMetadata.endpointUri(metadata(), path);
	}

	/**
	 * Gets the key this provider signs with by default, which is the first signing
	 * key configured.
	 *
	 * @return issuer signing key
	 * @throws IllegalStateException if no configured key can sign, or a configured
	 *                               key has no {@code kid} or shares another's
	 */
	public WebKey issuerKey() {
		return issuerKey(null);
	}

	/**
	 * Gets a key this provider signs with.
	 *
	 * <p>
	 * A key with no {@code alg}, or one whose algorithm is for encryption, is never
	 * selected: it could not sign, and the discovery document doesn't advertise it.
	 * That makes the algorithms a relying party is told about and the keys
	 * available to sign with the same set.
	 * </p>
	 *
	 * @param algorithm required signature algorithm, or {@code null} for the first
	 *                  signing key configured
	 * @return issuer signing key
	 * @throws IllegalStateException if no configured key can sign with
	 *                               {@code algorithm}, or a configured key has no
	 *                               {@code kid} or shares another's
	 */
	public WebKey issuerKey(Algorithm algorithm) {
		for (final var jwk : keys(configuration().getJwks())) {
			final var keyAlgorithm = jwk.getAlgorithm();
			if (isSigning(keyAlgorithm) //
					&& (algorithm == null || algorithm.equals(keyAlgorithm)))
				return jwk;
		}

		throw new IllegalStateException("No issuer signing key" + (algorithm == null ? "" : " for " + algorithm.alg));
	}

	/**
	 * Gets the configured key something this provider signed is verified with.
	 *
	 * <p>
	 * Selected by the {@code kid} the signature names, rather than by which key
	 * signs today, so what was signed before a key rotation still verifies for as
	 * long as the key that signed it remains configured &mdash; a rotation that
	 * adds a new key ahead of the old one doesn't spend every outstanding
	 * authorization code and refresh token. A signature naming no key never
	 * verifies: every key this provider signs with is named, so there is no
	 * default to fall back to that this provider could have signed with.
	 * </p>
	 *
	 * @param keyId     {@code kid} the signature names
	 * @param algorithm {@code alg} the signature declares
	 * @return verification key
	 * @throws NullPointerException  if {@code keyId} is {@code null}
	 * @throws IllegalStateException if no configured key has {@code keyId} and
	 *                               signs with {@code algorithm}, or a configured
	 *                               key has no {@code kid} or shares another's
	 */
	public WebKey verificationKey(String keyId, Algorithm algorithm) {
		final var jwk = findVerificationKey(configuration().getJwks(), keyId, algorithm);
		if (jwk == null)
			throw new IllegalStateException("No issuer signing key " + keyId);
		return jwk;
	}

	/**
	 * Renders the JWK Set this provider publishes, which is what a relying party
	 * verifies an issued token against.
	 *
	 * <p>
	 * Every key is reduced to {@link WebKey#wellKnown() its well-known form} before
	 * it goes in, so nothing but public material is published however a deployment
	 * configured its keys. A key with nothing left after that reduction &mdash; a
	 * shared secret, which has no public half to publish &mdash; is skipped rather
	 * than emitted as an empty entry.
	 * </p>
	 *
	 * <p>
	 * Serialized here, unlike the discovery document, because a JWK Set is a
	 * cryptographic representation rather than a document a deployment has any say
	 * in: RFC 7517 fixes what it looks like, and getting it wrong would publish the
	 * wrong key material. Serving it at
	 * {@link OidcProviderMetadata#JWKS_PATH the path the discovery document
	 * advertises} is still the transport's.
	 * </p>
	 *
	 * @return JWK Set document
	 * @throws IllegalStateException if a configured key has no {@code kid} or
	 *                               shares another's
	 * @see <a href="https://www.rfc-editor.org/rfc/rfc7517">RFC 7517</a>
	 */
	public String publishedJwks() {
		final List<WebKey> published = new ArrayList<>();

		for (final var jwk : keys(configuration().getJwks())) {
			final var wellKnown = jwk.wellKnown();
			if (wellKnown.getPublicKey() != null)
				published.add(wellKnown);
		}

		return WebKey.asJwks(published);
	}

	/**
	 * Resolves the key a provider signature is verified with, from a configured
	 * key set.
	 *
	 * <p>
	 * Shared by everything that checks a signature this provider made, so the
	 * rules are applied once: the key is the one whose {@code kid} the signature
	 * names exactly, and it must declare a signing algorithm equal to the one the
	 * signature's header declares. An encryption key carrying the named
	 * {@code kid} is not a candidate, and neither is a signing key for a different
	 * algorithm. Since a {@code kid} is unique across the set, there is never a
	 * second candidate to consider.
	 * </p>
	 *
	 * <p>
	 * Answers {@code null} rather than throwing when nothing matches, so each
	 * caller reports a failed lookup in its own terms; a key set that breaks the
	 * naming rules is a configuration fault, and throws for every caller alike.
	 * </p>
	 *
	 * @param jwks      configured key set; {@code null} configures none
	 * @param keyId     {@code kid} the signature names
	 * @param algorithm {@code alg} the signature declares
	 * @return verification key; {@code null} if no configured key matches
	 * @throws NullPointerException  if {@code keyId} is {@code null}
	 * @throws IllegalStateException if a configured key has no {@code kid} or
	 *                               shares another's
	 */
	static WebKey findVerificationKey(Iterable<WebKey> jwks, String keyId, Algorithm algorithm) {
		Objects.requireNonNull(keyId, "Missing kid");

		for (final var jwk : keys(jwks)) {
			final var keyAlgorithm = jwk.getAlgorithm();
			if (keyId.equals(jwk.getKeyId()) //
					&& isSigning(keyAlgorithm) //
					&& keyAlgorithm.equals(algorithm))
				return jwk;
		}

		return null;
	}

	/**
	 * Reads a configured key set, checking that every key in it is named.
	 *
	 * <p>
	 * A {@code null} entry is passed over, as it always has been, but still counts
	 * toward the position a fault is reported at, so the position matches the
	 * configuration it was read from.
	 * </p>
	 *
	 * @param jwks configured key set; {@code null} configures none
	 * @return every non-{@code null} key, in configured order
	 * @throws IllegalStateException if a key has no {@code kid}, or has one an
	 *                               earlier key already has
	 */
	static List<WebKey> keys(Iterable<WebKey> jwks) {
		final List<WebKey> keys = new ArrayList<>();
		if (jwks == null)
			return keys;

		final Set<String> keyIds = new HashSet<>();
		var position = 0;
		for (final var jwk : jwks) {
			final var entry = position++;
			if (jwk == null)
				continue;

			final var keyId = jwk.getKeyId();
			if (keyId == null)
				throw new IllegalStateException("Issuer key " + entry + " has no kid");
			if (!keyIds.add(keyId))
				throw new IllegalStateException("Issuer key " + entry + " repeats kid " + keyId);

			keys.add(jwk);
		}

		return keys;
	}

	/**
	 * Determines whether a key's algorithm is one it can sign with.
	 *
	 * @param algorithm key's {@code alg}; {@code null} if it declares none
	 * @return true if the algorithm is for signing; else false
	 */
	private static boolean isSigning(Algorithm algorithm) {
		return algorithm != null //
				&& Use.SIGN.equals(algorithm.use);
	}

}
