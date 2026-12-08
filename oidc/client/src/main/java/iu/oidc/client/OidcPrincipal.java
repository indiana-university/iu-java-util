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
package iu.oidc.client;

import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.Logger;

import edu.iu.IuIterable;
import edu.iu.IuWebUtils;
import edu.iu.jwt.IuAuthorizationDetails;
import edu.iu.jwt.WebToken;
import edu.iu.oidc.IuOidcPrincipal;
import iu.oidc.client.config.IuOidcClientReference;
import jakarta.json.JsonObject;

/**
 * {@link IuOidcPrincipal} implementation class.
 *
 * <p>
 * Presents ID token and userinfo claims as a single claim set, and brokers
 * access tokens for remote resources. The access token issued alongside the ID
 * token is returned directly for resources covered by the client's own resource
 * URI, and for resources named as an audience by a verified access token. Any
 * other resource covered by a configured API resource URI is reached by an
 * on-behalf-of exchange with the OpenID Provider's token endpoint; those grants
 * are cached per API resource for the life of the principal.
 * </p>
 */
public class OidcPrincipal implements IuOidcPrincipal {

	private static final Logger LOG = Logger.getLogger(OidcPrincipal.class.getName());

	private final WebToken idToken;
	private final JsonObject userinfoClaims;
	private final WebToken userinfo;
	private final String setCookie;
	private final IuOidcClientReference config;
	private final String accessToken;
	private final WebToken verifiedAccessToken;
	private final String scope;
	private final Iterable<? extends IuAuthorizationDetails> authorizationDetails;
	private final String principalNameClaimName;

	/** On-behalf-of grants by API root resource URI; synchronized on itself. */
	private final Map<URI, OidcTokenGrant> grants = new HashMap<>();

	/**
	 * Constructor.
	 *
	 * @param idToken                verified ID token
	 * @param userinfoClaims         claims provided by the userinfo endpoint; MUST
	 *                               include a sub claim matching the ID token
	 * @param setCookie              set-cookie header value to pass back to the
	 *                               user agent if session state changed assembling
	 *                               the principal
	 * @param config                 OIDC client configuration reference; supplies
	 *                               the client's own resource URI and downstream
	 *                               API resource URIs
	 * @param accessToken            access token issued with the ID token
	 * @param verifiedAccessToken    {@code accessToken} parsed and verified as a
	 *                               JWT issued by the OpenID Provider; null if it
	 *                               couldn't be verified as such, in which case its
	 *                               audience is not considered
	 * @param scope                  granted, either from token response or original
	 *                               request if token response omits scope
	 * @param authorizationDetails   authorization details released by the
	 *                               authorization server; considered before details
	 *                               released via token claim
	 * @param principalNameClaimName claim name for principal name; null to use
	 *                               "sub"
	 */
	public OidcPrincipal(WebToken idToken, JsonObject userinfoClaims, String setCookie, IuOidcClientReference config,
			String accessToken, WebToken verifiedAccessToken, String scope,
			Iterable<? extends IuAuthorizationDetails> authorizationDetails, String principalNameClaimName) {
		this.idToken = idToken;

		if (!userinfoClaims.containsKey("sub"))
			throw new IllegalArgumentException("userinfo missing sub claim");
		if (!userinfoClaims.getString("sub").equals(idToken.getSubject()))
			throw new IllegalArgumentException("userinfo sub claim doesn't match id token");
		this.userinfoClaims = userinfoClaims;
		try {
			this.userinfo = WebToken.of(userinfoClaims);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("userinfo failed validation", e);
		}

		this.setCookie = setCookie;

		this.config = config;
		this.accessToken = accessToken;
		this.verifiedAccessToken = verifiedAccessToken;
		this.scope = scope;
		this.authorizationDetails = authorizationDetails;
		this.principalNameClaimName = principalNameClaimName;
	}

	@Override
	public String getName() {
		if (principalNameClaimName != null) {
			final var idTokenValue = idToken.getClaim(principalNameClaimName, String.class);
			if (idTokenValue != null)
				return idTokenValue;
			final var userinfoValue = userinfo.getClaim(principalNameClaimName, String.class);
			if (userinfoValue != null)
				return userinfoValue;
		}
		return idToken.getSubject();
	}

	@Override
	public String getSetCookie() {
		return setCookie;
	}

	@Override
	public WebToken getIdToken() {
		return idToken;
	}

	@Override
	public <T> T getClaim(String name, Class<T> type) {
		final var idTokenClaimValue = idToken.getClaim(name, type);
		if (idTokenClaimValue != null)
			return idTokenClaimValue;

		if (!userinfoClaims.containsKey(name))
			return null;

		return userinfo.getClaim(name, type);
	}

	@Override
	public boolean hasScope(Iterable<String> scopes) {
		// null, like an empty request, asks for nothing and so is granted nothing
		if (scopes == null)
			return false;

		// RFC 6749 §3.3 delimits by space; tolerate runs of whitespace and never let
		// an empty token produced by leading or doubled delimiters match anything
		final Set<String> granted = new HashSet<>();
		if (this.scope != null)
			for (final var claimedScope : this.scope.split("\\s+"))
				if (!claimedScope.isEmpty())
					granted.add(claimedScope);

		for (final var scope : scopes) {
			// granted holds no blank token, so a null or blank name never matches
			if (granted.contains(scope)) {
				LOG.info(() -> "scope-allow:" + scope + "; " + getName());
				return true;
			}

			LOG.info(() -> "scope-deny:" + scope + "; " + getName());
		}

		return false;
	}

	@Override
	public boolean hasRole(Iterable<String> roles) {
		if (roles == null)
			return false;

		final var configuredRoles = config.getClient().getRoles();

		final Iterable<String> claimedRoles;
		final var rolesClaim = idToken.getClaim("roles", String[].class);
		if (rolesClaim == null)
			return false;
		else
			claimedRoles = IuIterable.iter(rolesClaim);

		for (final var role : roles) {
			// a null role names nothing to grant: denied, never dereferenced
			if (role == null) {
				LOG.info(() -> "role-deny:null; " + getName());
				continue;
			}

			var configured = false;
			if (configuredRoles != null)
				for (final var configuredRole : configuredRoles)
					if (role.equalsIgnoreCase(configuredRole)) {
						configured = true;
						break;
					}
			if (!configured) {
				LOG.fine(() -> "configured roles " + IuIterable.print(configuredRoles));
				LOG.info(() -> "role-deny-noconfig:" + role + "; " + getName());
				continue;
			}

			// a null entry in the roles claim matches nothing
			for (final var claimedRole : claimedRoles)
				if (role.equalsIgnoreCase(claimedRole)) {
					LOG.info(() -> "role-allow:" + role + "; " + getName());
					return true;
				}

			LOG.info(() -> "role-deny:" + role + "; " + getName());
		}

		return false;
	}

	@Override
	public <T extends IuAuthorizationDetails> Iterable<T> getAuthorizationDetails(Class<T> detailInterface,
			String type) {
		if (authorizationDetails != null) {
			// as its runtime type, so a detail writes every property it has
			final var jsonb = WebToken.jsonb();
			return IuIterable.map(IuIterable.filter(authorizationDetails, a -> type.equals(a.getType())),
					a -> jsonb.fromJson(jsonb.toJson(a), detailInterface));
		} else
			return idToken.getAuthorizationDetails(detailInterface, type);
	}

	@Override
	public String getAccessToken(URI resourceUri) throws IOException {
		if (isDirectlyAuthorized(resourceUri))
			return accessToken;

		final Supplier<String> error = () -> "invalid resource URI " + resourceUri + (verifiedAccessToken == null
				? "; access token not verified"
				: "; access token doesn't include resource URI as audience " + verifiedAccessToken.getAudience());

		final var apiResource = selectApiResource(resourceUri);
		if (apiResource == null)
			return null;

		try {
			return oboGrant(apiResource).getTokenResponse().getAccessToken();
		} catch (Throwable e) {
			// the on-behalf-of exchange doesn't know why it was needed; attach that
			// context so a failed exchange reports the resource and audience mismatch
			e.addSuppressed(new IllegalArgumentException(error.get()));
			throw e;
		}
	}

	/**
	 * Determines whether the access token issued with the ID token may be sent to a
	 * resource as-is, without an on-behalf-of exchange.
	 *
	 * @param resourceUri resource URI
	 * @return true if the resource is covered by the client's own resource URI, or
	 *         named as an audience by the verified access token; else false
	 */
	private boolean isDirectlyAuthorized(URI resourceUri) {
		if (IuWebUtils.isRootOf(config.getResourceUri(), resourceUri))
			return true;

		if (verifiedAccessToken == null)
			return false;

		final var audience = verifiedAccessToken.getAudience();
		if (audience == null)
			return false;

		for (final var aud : audience)
			if (IuWebUtils.isRootOf(aud, resourceUri))
				return true;

		return false;
	}

	/**
	 * Selects the most specific configured API root resource URI that covers a
	 * resource URI.
	 *
	 * @param resourceUri resource URI
	 * @return API root resource URI; null if no configured API resource covers
	 *         {@code resourceUri}
	 */
	private URI selectApiResource(URI resourceUri) {
		final var apiResources = config.getApiResources();
		if (apiResources == null)
			return null;

		URI apiResource = null;
		for (final var configured : apiResources)
			if (IuWebUtils.isRootOf(configured, resourceUri) //
					&& (apiResource == null //
							|| IuWebUtils.isRootOf(apiResource, configured)))
				apiResource = configured;

		return apiResource;
	}

	/**
	 * Gets the on-behalf-of grant for an API root resource URI, creating and
	 * caching one on first use.
	 *
	 * @param apiResource API root resource URI
	 * @return {@link OidcTokenGrant}
	 */
	private OidcTokenGrant oboGrant(URI apiResource) {
		synchronized (grants) {
			return grants.computeIfAbsent(apiResource, a -> new OnBehalfOfGrant(config, a, accessToken));
		}
	}

	@Override
	public String toString() {
		return "OidcPrincipal [idToken=" + idToken + ", userinfoClaims=" + userinfoClaims + "]";
	}

}
