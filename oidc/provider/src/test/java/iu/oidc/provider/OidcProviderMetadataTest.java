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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import edu.iu.crypt.WebKey;
import edu.iu.crypt.WebKey.Algorithm;
import edu.iu.oidc.IuOidcProviderMetadata;
import edu.iu.oidc.config.IuOidcClaimsSource;
import edu.iu.oidc.config.IuOidcClaimsSource.Usage;
import edu.iu.oidc.config.IuOidcProviderConfiguration;

@SuppressWarnings("javadoc")
public class OidcProviderMetadataTest {

	private static final URI ISSUER = URI.create("https://example.iu.edu/oidc");

	/**
	 * Properties the wrapper answers for itself, so the delegation sweep below has
	 * to skip them: the five derived endpoints, response and subject types, the
	 * grant types, the two signing algorithm lists, the supported scopes and the
	 * claims derived from them, the four request parameter flags naming what the
	 * authorization endpoint never reads, and the one default the interface
	 * already supplies.
	 *
	 * <p>
	 * Each needs an assertion of its own, since the sweep no longer reaches it.
	 * </p>
	 */
	private static final Set<String> NOT_DELEGATED = Set.of( //
			"getIssuer", "getAuthorizationEndpoint", "getTokenEndpoint", "getUserinfoEndpoint", "getJwksUri",
			"getResponseTypesSupported", "getSubjectTypesSupported", "getGrantTypesSupported",
			"getIdTokenSigningAlgValuesSupported", "getUserinfoSigningAlgValuesSupported",
			"isClaimsParameterSupported", "isRequestParameterSupported", "isRequestUriParameterSupported",
			"isRequireRequestUriRegistration", "getScopesSupported", "getClaimsSupported",
			"getTokenEndpointAuthMethodsSupported", "getCodeChallengeMethodsSupported",
			"isAuthorizationResponseIssParameterSupported");

	/** Answers a distinct, comparable value for one metadata property. */
	private static Object stub(Method property) {
		final var returnType = property.getReturnType();
		if (URI.class.equals(returnType))
			return URI.create("test:" + property.getName());
		if (boolean.class.equals(returnType))
			return true;
		return List.of(property.getName());
	}

	/** Answers a configuration over one metadata document and key set. */
	private static IuOidcProviderConfiguration provider(IuOidcProviderMetadata metadata, Iterable<WebKey> jwks) {
		return new IuOidcProviderConfiguration() {

			@Override
			public IuOidcProviderMetadata getMetadata() {
				return metadata;
			}

			@Override
			public Iterable<WebKey> getJwks() {
				return jwks;
			}
		};
	}

	/** Answers metadata declaring only an issuer, which every endpoint needs. */
	private static IuOidcProviderMetadata issuedBy(URI issuer) {
		final var metadata = mock(IuOidcProviderMetadata.class);
		when(metadata.getIssuer()).thenReturn(issuer);
		return metadata;
	}

	/** Answers a key configured with one algorithm. */
	private static WebKey key(Algorithm algorithm) {
		final var jwk = mock(WebKey.class);
		when(jwk.getAlgorithm()).thenReturn(algorithm);
		return jwk;
	}

	/** Names a claim for a scope OpenID Connect doesn't define. */
	private final IuOidcClaimsSource claimsSource = mock(IuOidcClaimsSource.class);

	/** Wraps metadata declaring only an issuer, with no keys configured. */
	private OidcProviderMetadata metadata(URI issuer) {
		return new OidcProviderMetadata(provider(issuedBy(issuer), null), () -> claimsSource);
	}

	@Test
	void testMetadataIsRequired() {
		final var provider = provider(null, null);
		assertEquals("Missing provider metadata", assertThrows(NullPointerException.class, //
				() -> new OidcProviderMetadata(provider, () -> claimsSource)).getMessage());
	}

	@Test
	void testTheIssuerIsReadFromConfiguration() {
		// only the deployment knows the URI it is reachable at
		assertEquals(ISSUER, metadata(ISSUER).getIssuer());
	}

	@Test
	void testEveryEndpointIsBuiltFromTheIssuer() {
		final var metadata = metadata(ISSUER);
		assertEquals(URI.create("https://example.iu.edu/oidc/authorize"), metadata.getAuthorizationEndpoint());
		assertEquals(URI.create("https://example.iu.edu/oidc/token"), metadata.getTokenEndpoint());
		assertEquals(URI.create("https://example.iu.edu/oidc/userinfo"), metadata.getUserinfoEndpoint());
		assertEquals(URI.create("https://example.iu.edu/oidc/.well-known/jwks"), metadata.getJwksUri());
	}

	@Test
	void testATrailingSlashOnTheIssuerDoesntBecomeAnEmptySegment() {
		assertEquals(URI.create("https://example.iu.edu/oidc/authorize"),
				metadata(URI.create("https://example.iu.edu/oidc/")).getAuthorizationEndpoint());
	}

	@Test
	void testAnEmptyPathNamesTheIssuerItself() {
		assertEquals(ISSUER, OidcProviderMetadata.endpointUri(issuedBy(ISSUER), ""));
	}

	@Test
	void testAnEndpointCantBeNamedWithoutAnIssuer() {
		final var metadata = metadata(null);
		assertEquals("Missing issuer",
				assertThrows(NullPointerException.class, metadata::getTokenEndpoint).getMessage());
	}

	@Test
	void testOnlySigningKeysNameASigningAlgorithm() {
		// a null entry, a key with no algorithm, and an encryption algorithm are all
		// skipped; the rest are named once each, in the order the keys are configured
		final Iterable<WebKey> jwks = Arrays.asList(null, key(null), key(Algorithm.RSA_OAEP), key(Algorithm.ES384),
				key(Algorithm.ES256), key(Algorithm.ES384));

		final var metadata = new OidcProviderMetadata(provider(issuedBy(ISSUER), jwks), () -> claimsSource);
		assertIterableEquals(List.of("ES384", "ES256"), metadata.getIdTokenSigningAlgValuesSupported());

		// one set of issuer keys signs both the ID token and the UserInfo response
		assertIterableEquals(List.of("ES384", "ES256"), metadata.getUserinfoSigningAlgValuesSupported());
	}

	@Test
	void testNoKeysMeansNoSigningAlgorithms() {
		assertIterableEquals(List.of(), metadata(ISSUER).getIdTokenSigningAlgValuesSupported());
	}

	@Test
	void testRequestObjectsAreNeverAdvertised() {
		// the authorization endpoint reads neither, so neither is advertised, even
		// over a configuration claiming otherwise and the default of true an omitted
		// request_uri_parameter_supported would otherwise read as
		final var configured = issuedBy(ISSUER);
		when(configured.isRequestParameterSupported()).thenReturn(true);
		when(configured.isRequestUriParameterSupported()).thenReturn(true);

		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> claimsSource);
		assertFalse(metadata.isRequestParameterSupported());
		assertFalse(metadata.isRequestUriParameterSupported());
	}

	@Test
	void testUnreadRequestParametersAreNeverAdvertised() {
		// the authorization endpoint reads no claims parameter, and with request_uri
		// unsupported there is nothing whose registration could be required
		final var configured = issuedBy(ISSUER);
		when(configured.isClaimsParameterSupported()).thenReturn(true);
		when(configured.isRequireRequestUriRegistration()).thenReturn(true);

		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> claimsSource);
		assertFalse(metadata.isClaimsParameterSupported());
		assertFalse(metadata.isRequireRequestUriRegistration());
	}

	/**
	 * Names the metadata properties, skipping the synthetic members instrumentation
	 * adds to the interface at run time.
	 */
	private static Iterable<Method> properties() {
		final List<Method> properties = new ArrayList<>();
		for (final var method : IuOidcProviderMetadata.class.getDeclaredMethods())
			if (Modifier.isPublic(method.getModifiers()) //
					&& !Modifier.isStatic(method.getModifiers()) //
					&& !method.isSynthetic() //
					&& method.getParameterCount() == 0)
				properties.add(method);
		return properties;
	}

	@Test
	void testDelegatesEveryPropertyItDoesntDerive() throws Exception {
		final var configured = mock(IuOidcProviderMetadata.class,
				withSettings().defaultAnswer(a -> stub(a.getMethod())));
		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> claimsSource);

		final Set<String> delegated = new LinkedHashSet<>();
		for (final var property : properties())
			if (!NOT_DELEGATED.contains(property.getName())) {
				assertEquals(stub(property), property.invoke(metadata), property.getName());
				delegated.add(property.getName());
			}

		// a name misspelled in NOT_DELEGATED would skip a property the sweep is here to
		// check, and pass for having checked nothing
		final Set<String> names = new LinkedHashSet<>();
		for (final var property : properties())
			names.add(property.getName());
		assertTrue(names.containsAll(NOT_DELEGATED), NOT_DELEGATED::toString);
		assertFalse(delegated.isEmpty());
	}

	@Test
	void testWhatItDerivesOutranksWhatWasConfigured() {
		final var configured = issuedBy(ISSUER);
		// configured values the deployment doesn't get to choose
		when(configured.getTokenEndpoint()).thenReturn(URI.create("https://elsewhere.iu.edu/token"));
		when(configured.getResponseTypesSupported()).thenReturn(List.of("id_token", "token"));
		when(configured.getSubjectTypesSupported()).thenReturn(List.of("pairwise"));
		when(configured.getGrantTypesSupported()).thenReturn(List.of("implicit"));
		when(configured.getIdTokenSigningAlgValuesSupported()).thenReturn(List.of("HS256"));
		when(configured.getScopesSupported()).thenReturn(List.of("openid", "profile"));

		final var metadata = new OidcProviderMetadata(provider(configured, List.of(key(Algorithm.ES256))),
				() -> claimsSource);
		assertEquals(URI.create("https://example.iu.edu/oidc/token"), metadata.getTokenEndpoint());
		assertIterableEquals(List.of("code"), metadata.getResponseTypesSupported());
		assertIterableEquals(List.of("public"), metadata.getSubjectTypesSupported());
		assertIterableEquals(List.of("authorization_code", "refresh_token", "client_credentials",
				"urn:ietf:params:oauth:grant-type:token-exchange"), metadata.getGrantTypesSupported());
		assertIterableEquals(List.of("ES256"), metadata.getIdTokenSigningAlgValuesSupported());

		// the two this provider implements whatever a document says, then whatever was
		// configured, in the order it was configured
		assertIterableEquals(List.of("openid", "offline_access", "profile"), metadata.getScopesSupported());
	}

	@Test
	void testWhatIsEnforcedIsWhatIsAdvertised() {
		// a deployment that could state these could state something the endpoints do
		// not honor, and a client would believe it
		final var configured = issuedBy(ISSUER);
		when(configured.getTokenEndpointAuthMethodsSupported()).thenReturn(List.of("tls_client_auth"));
		when(configured.getCodeChallengeMethodsSupported()).thenReturn(List.of("plain"));
		when(configured.isAuthorizationResponseIssParameterSupported()).thenReturn(false);

		final var metadata = new OidcProviderMetadata(provider(configured, List.of(key(Algorithm.ES256))),
				() -> claimsSource);

		assertIterableEquals(
				List.of("client_secret_basic", "client_secret_post", "client_secret_jwt", "private_key_jwt", "none"),
				metadata.getTokenEndpointAuthMethodsSupported());

		// S256 only, which is the one OidcAuthorizeEndpoint accepts; publishing it is
		// what lets a client rely on PKCE rather than assume it is ignored
		assertIterableEquals(List.of("S256"), metadata.getCodeChallengeMethodsSupported());

		assertTrue(metadata.isAuthorizationResponseIssParameterSupported());
	}

	@Test
	void testTheScopesItImplementsAreAdvertisedWithNothingConfigured() {
		// OpenID Connect Discovery requires openid be supported at all, and the token
		// endpoint answers a refresh token without a deployment having to say so
		final var configured = issuedBy(ISSUER);
		when(configured.getScopesSupported()).thenReturn(null);

		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> claimsSource);
		assertIterableEquals(List.of("openid", "offline_access"), metadata.getScopesSupported());
	}

	@Test
	void testClaimsAreDerivedFromTheScopesThatAdmitThem() {
		// a claim advertised that no scope admits would never be released, and one a
		// scope admits but this omits would be released and never advertised
		final var configured = issuedBy(ISSUER);
		when(configured.getScopesSupported()).thenReturn(List.of("email", "address"));
		// stubbed rather than left alone: a mock answers an unstubbed Iterable with an
		// empty one, which is not the same branch as a document declaring none
		when(configured.getClaimsSupported()).thenReturn(null);

		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> claimsSource);
		assertIterableEquals(List.of("sub", "email", "email_verified", "address"), metadata.getClaimsSupported());

		// offline_access binds no claim, and openid binds only the subject, so a
		// deployment configuring no claim scope still advertises sub
		verifyNoInteractions(claimsSource);
	}

	@Test
	void testAScopeOpenIdConnectDoesntDefineIsTheClaimsSourcesToAnswerFor() {
		final var configured = issuedBy(ISSUER);
		when(configured.getScopesSupported()).thenReturn(List.of("email", "iu:affiliation"));
		when(configured.getClaimsSupported()).thenReturn(List.of("iu:legacy"));
		when(claimsSource.admitted(Set.of("iu:affiliation"), Usage.USERINFO)).thenReturn(Set.of("affiliation"));

		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> claimsSource);

		// the sets §5.4 fixes, what the source names for the rest, and a configured
		// claim the deployment releases by some means this doesn't model
		assertIterableEquals(List.of("sub", "email", "email_verified", "affiliation", "iu:legacy"),
				metadata.getClaimsSupported());
	}

	@Test
	void testASourceIsOnlyAskedForClaimsWhenOneCouldBeBound() {
		// the supplier is read, not the source, so a deployment with no scopes of its
		// own serves discovery without one bound
		final var configured = issuedBy(ISSUER);
		when(configured.getScopesSupported()).thenReturn(List.of("iu:affiliation"));

		final var metadata = new OidcProviderMetadata(provider(configured, null), () -> null);
		assertEquals("Missing claims source",
				assertThrows(NullPointerException.class, metadata::getClaimsSupported).getMessage());
	}

}
