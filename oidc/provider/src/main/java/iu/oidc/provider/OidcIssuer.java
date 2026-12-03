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
import java.util.List;
import java.util.Objects;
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
	 * @throws IllegalStateException if no configured key can sign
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
	 *                               {@code algorithm}
	 */
	public WebKey issuerKey(Algorithm algorithm) {
		final var jwks = configuration().getJwks();
		if (jwks != null)
			for (final var jwk : jwks) {
				if (jwk == null)
					continue;

				final var keyAlgorithm = jwk.getAlgorithm();
				if (keyAlgorithm != null //
						&& Use.SIGN.equals(keyAlgorithm.use) //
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
	 * authorization code and refresh token. A signature naming no key can only
	 * have come from a key configured without one, so it falls back to
	 * {@link #issuerKey() the default}.
	 * </p>
	 *
	 * @param keyId {@code kid} the signature names, or {@code null} if it names
	 *              none
	 * @return verification key
	 * @throws IllegalStateException if no configured key has {@code keyId}
	 */
	public WebKey verificationKey(String keyId) {
		if (keyId == null)
			return issuerKey();

		final var jwks = configuration().getJwks();
		if (jwks != null)
			for (final var jwk : jwks)
				if (jwk != null //
						&& keyId.equals(jwk.getKeyId()))
					return jwk;

		throw new IllegalStateException("No issuer signing key " + keyId);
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
	 * @see <a href="https://www.rfc-editor.org/rfc/rfc7517">RFC 7517</a>
	 */
	public String publishedJwks() {
		final List<WebKey> published = new ArrayList<>();

		final var jwks = configuration().getJwks();
		if (jwks != null)
			for (final var jwk : jwks) {
				if (jwk == null)
					continue;

				final var wellKnown = jwk.wellKnown();
				if (wellKnown.getPublicKey() != null)
					published.add(wellKnown);
			}

		return WebKey.asJwks(published);
	}

}
