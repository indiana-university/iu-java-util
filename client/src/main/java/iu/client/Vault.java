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
package iu.client;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

import edu.iu.IuException;
import edu.iu.IuRefreshableCache;
import edu.iu.IuRefreshableCacheConfiguration;
import edu.iu.IuRefreshableCacheHint;
import edu.iu.IuRuntimeEnvironment;
import edu.iu.UnsafeConsumer;
import edu.iu.UnsafeFunction;
import edu.iu.client.HttpException;
import edu.iu.client.HttpResponseHandler;
import edu.iu.client.IuHttp;
import edu.iu.client.IuJson;
import edu.iu.client.IuJsonAdapter;
import edu.iu.client.IuVault;
import edu.iu.client.IuVaultKeyedValue;
import edu.iu.client.IuVaultSecret;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;

/**
 * Provides access to secrets stored in HashiCorp Vault.
 * 
 */
public final class Vault implements IuVault {

	private static final Logger LOG = Logger.getLogger(Vault.class.getName());

	/**
	 * Authentication method types.
	 */
	private enum AuthType {
		/** AppRole authentication using role_id and secret_id */
		APPROLE,
		/** Kubernetes authentication using JWT and role */
		KUBERNETES
	}

	/**
	 * Implements {@link IuVault#of(Properties, jakarta.json.bind.Jsonb)}, and
	 * {@link IuVault#RUNTIME} with the IU default conversions.
	 * 
	 * @param properties   optional property overrides
	 * @param valueAdapter value adapter function
	 * @return {@link Vault} instance
	 */
	public static Vault of(Properties properties, Function<Type, IuJsonAdapter<?>> valueAdapter) {
		final var endpoint = prop(properties, "iu.vault.endpoint", URI::create);
		if (endpoint == null) {
			if (properties == null)
				return null;
			else
				throw new NullPointerException("Missing iu.vault.endpoint");
		}

		final var cacheConfig = cacheConfiguration(prop(properties, "iu.vault.cacheTtl", Duration::parse));

		final var secretNames = prop(properties, "iu.vault.secrets", a -> a.split(","));
		final var token = prop(properties, "iu.vault.token", a -> a);
		final var cubbyhole = "true".equals(prop(properties, "iu.vault.cubbyhole", a -> a));
		if (token != null)
			return new Vault(endpoint, secretNames, token, cubbyhole, valueAdapter, cacheConfig);
		else {
			final var loginEndpoint = Objects.requireNonNull( //
					prop(properties, "iu.vault.loginEndpoint", URI::create),
					"Missing iu.vault.loginEndpoint or iu.vault.token");

			// Check for Kubernetes auth properties
			final var kubeRole = prop(properties, "iu.vault.kubeRole", a -> a);
			final var tokenPath = prop(properties, "iu.vault.tokenPath", a -> a);

			if (kubeRole != null) {
				// Use Kubernetes authentication
				final var effectiveTokenPath = tokenPath != null ? tokenPath : "/var/run/secrets/tokens/vault-jwt";
				return new Vault(endpoint, secretNames, loginEndpoint, AuthType.KUBERNETES, kubeRole,
						effectiveTokenPath, cubbyhole, valueAdapter, cacheConfig);
			} else {
				// Use AppRole authentication
				final var roleId = Objects.requireNonNull( //
						prop(properties, "iu.vault.roleId", a -> a), "Missing iu.vault.roleId");
				final var secretId = Objects.requireNonNull( //
						prop(properties, "iu.vault.secretId", a -> a), "Missing iu.vault.secretId");

				return new Vault(endpoint, secretNames, loginEndpoint, AuthType.APPROLE, roleId, secretId, cubbyhole,
						valueAdapter, cacheConfig);
			}
		}
	}

	/**
	 * Creates the refresh-ahead cache configuration for a Vault cache lifetime.
	 *
	 * <p>
	 * A configured cache refreshes after half of its lifetime, leaving the other
	 * half to serve the last good value while Vault is unavailable. A null lifetime
	 * disables caching.
	 * </p>
	 *
	 * @param cacheTtl cache lifetime; null to disable caching
	 * @return cache configuration
	 */
	static IuRefreshableCacheConfiguration cacheConfiguration(Duration cacheTtl) {
		return new IuRefreshableCacheConfiguration() {
			@Override
			public Duration getRefreshTtl() {
				return cacheTtl == null ? null : cacheTtl.dividedBy(2L);
			}

			@Override
			public Duration getCacheTtl() {
				return cacheTtl;
			}
		};
	}

	/**
	 * Determines if the {@link IuVault#RUNTIME} is configured and will be non-null.
	 * 
	 * @return true if {@link IuVault#RUNTIME} is configured; else false
	 */
	public static boolean isConfigured() {
		return prop(null, "iu.vault.endpoint", URI::create) != null;
	}

	/**
	 * Reads a configuration property.
	 * 
	 * @param <T>                 property type
	 * @param properties          runtime environment overrides
	 * @param name                property name
	 * @param textToValueFunction conversion function
	 * @return property value
	 */
	static <T> T prop(Properties properties, String name, Function<String, T> textToValueFunction) {
		if (properties != null) {
			final var propertyValue = properties.getProperty(name);
			if (propertyValue != null)
				return textToValueFunction.apply(propertyValue);
		}

		return IuRuntimeEnvironment.envOptional(name, textToValueFunction);
	}

	/**
	 * How long a login request waits for the login endpoint to respond.
	 */
	static final Duration LOGIN_TIMEOUT = Duration.ofSeconds(30L);

	private final URI endpoint;
	private final String[] secretNames;
	private final URI loginEndpoint;
	private final AuthType authType;
	private final String roleInfo;
	private final String tokenInfo;
	private final boolean cubbyhole;
	private final Function<Type, IuJsonAdapter<?>> valueAdapter;
	private final IuRefreshableCache<String, JsonObject> secretCache;

	// guards token and tokenExpires: the expiry check, the login replacing an
	// expired token, and the read of the token a request sends happen under one
	// lock, so concurrent requests neither see a token nulled between check and use
	// nor each log in separately; the login is bounded by LOGIN_TIMEOUT so the
	// lock is always released, and waiters acquire it interruptibly
	private final ReentrantLock tokenLock = new ReentrantLock();
	private String token;
	private Instant tokenExpires;

	/**
	 * Unit test constructor.
	 * 
	 * @param endpoint     Vault URI
	 * @param secretNames  secret names
	 * @param token        static token
	 * @param cubbyhole    cubbyhole flag
	 * @param valueAdapter JSON adapter function
	 * @param cacheConfig  cache configuration
	 * @param cacheReader  cache function
	 */
	Vault(URI endpoint, String[] secretNames, String token, boolean cubbyhole,
			Function<Type, IuJsonAdapter<?>> valueAdapter, IuRefreshableCacheConfiguration cacheConfig,
			UnsafeFunction<String, JsonObject> cacheReader) {
		this.endpoint = endpoint;
		this.secretNames = secretNames;
		this.token = token;
		this.loginEndpoint = null;
		this.authType = null;
		this.roleInfo = null;
		this.tokenInfo = null;
		this.cubbyhole = cubbyhole;
		this.valueAdapter = valueAdapter;
		secretCache = newSecretCache(cacheConfig, cacheReader == null ? this::readSecret : cacheReader);
	}

	private Vault(URI endpoint, String[] secretNames, String token, boolean cubbyhole,
			Function<Type, IuJsonAdapter<?>> valueAdapter, IuRefreshableCacheConfiguration cacheConfig) {
		this(endpoint, secretNames, token, cubbyhole, valueAdapter, cacheConfig, null);
	}

	private Vault(URI endpoint, String[] secretNames, URI loginEndpoint, AuthType authType, String roleInfo,
			String tokenInfo, boolean cubbyhole, Function<Type, IuJsonAdapter<?>> valueAdapter,
			IuRefreshableCacheConfiguration cacheConfig) {
		this.endpoint = endpoint;
		this.secretNames = secretNames;
		this.token = null;
		this.loginEndpoint = loginEndpoint;
		this.authType = authType;
		this.roleInfo = roleInfo;
		this.tokenInfo = tokenInfo;
		this.cubbyhole = cubbyhole;
		this.valueAdapter = valueAdapter;
		secretCache = newSecretCache(cacheConfig, this::readSecret);
	}

	private IuRefreshableCache<String, JsonObject> newSecretCache(IuRefreshableCacheConfiguration cacheConfig,
			UnsafeFunction<String, JsonObject> cacheReader) {
		if (cacheConfig.getRefreshTtl() == null)
			return null;

		return new IuRefreshableCache<>(() -> cacheConfig, cacheReader, a -> IuRefreshableCacheHint.useDefaults());
	}

	@Override
	public Iterable<IuVaultKeyedValue<?>> list() {
		if (secretNames == null)
			throw new UnsupportedOperationException();

		final Map<String, IuVaultKeyedValue<?>> values = new LinkedHashMap<>();
		for (final var secretName : secretNames) {
			final var secret = getSecret(secretName);
			for (final var key : secret.getData().keySet())
				if (!values.containsKey(key))
					values.put(key, secret.get(key, Object.class));
		}

		return values.values();
	}

	@Override
	public IuVaultKeyedValue<String> get(String name) {
		return get(name, String.class);
	}

	@Override
	public <T> IuVaultKeyedValue<T> get(String name, Class<T> type) {
		if (secretNames == null)
			throw new UnsupportedOperationException();

		for (String secretName : secretNames) {
			final var secret = getSecret(secretName);
			if (secret.getData().containsKey(name))
				return secret.get(name, type);
		}

		return null;
	}

	@Override
	public IuVaultSecret getSecret(String secret) {
		class Ref {
			JsonObject data;
		}

		final var dataUri = dataUri(secret);

		final Ref ref;
		final Supplier<JsonObject> dataSupplier;
		final Supplier<JsonObject> metadataSupplier;

		final Function<JsonObject, JsonObject> convertData;
		final Function<JsonObject, JsonObject> convertMetadata;
		if (cubbyhole) {
			convertData = a -> a;
			convertMetadata = a -> null;
		} else {
			convertData = a -> a.getJsonObject("data");
			convertMetadata = a -> a.getJsonObject("metadata");
		}

		// the raw, unsplit document data and metadata are both read out of -- one
		// call, rather than one each, so a merge patch always pairs the data it
		// patches with the metadata (and CAS version) that actually describes it,
		// even when the cache refreshes between what would otherwise be two
		// independent reads
		final Supplier<JsonObject> rawSupplier;
		if (secretCache == null) {
			ref = new Ref();
			ref.data = readSecret(secret);
			rawSupplier = () -> ref.data;
		} else {
			ref = null;
			rawSupplier = () -> IuException.unchecked(secret, secretCache);
		}
		dataSupplier = () -> convertData.apply(rawSupplier.get());
		metadataSupplier = () -> convertMetadata.apply(rawSupplier.get());

		final Consumer<JsonObject> mergePatchConsumer;

		mergePatchConsumer = mergePatch -> IuException.unchecked(() -> {
			final var raw = rawSupplier.get();
			final var data = convertData.apply(raw);
			final var metadata = convertMetadata.apply(raw);

			final var updatedData = IuJson.PROVIDER.createMergePatch(mergePatch).apply(data).asJsonObject();

			final String dataRequestPayload;
			if (cubbyhole)
				dataRequestPayload = updatedData.toString();
			else {
				final var dataRequestPayloadBuilder = IuJson.object();
				dataRequestPayloadBuilder.add("options", IuJson.object().add("cas", metadata.getInt("version")));
				dataRequestPayloadBuilder.add("data", updatedData);
				dataRequestPayload = dataRequestPayloadBuilder.build().toString();
			}

			final HttpResponseHandler<?> responseHandler;
			if (cubbyhole)
				responseHandler = IuHttp.NO_CONTENT;
			else
				responseHandler = IuHttp.READ_JSON_OBJECT;

			if (cubbyhole && updatedData.isEmpty())
				IuHttp.send(dataUri, rb -> {
					rb.DELETE();
					this.authorize(rb);
				}, responseHandler);
			else
				IuHttp.send(dataUri, rb -> {
					rb.POST(BodyPublishers.ofString(dataRequestPayload));
					this.authorize(rb);
				}, responseHandler);

			final var delete = mergePatch.values().stream().allMatch(JsonValue.NULL::equals);
			LOG.config(() -> "vault:" + (delete ? "delete:" : "set:") + dataUri + ":" + mergePatch.keySet());

			final var mark = secretCache == null ? 0L : secretCache.mark();
			final var updated = readSecret(secret);
			if (secretCache == null)
				ref.data = updated;
			else
				secretCache.publish(secret, updated, mark);
		});

		return new VaultSecret(secret, dataUri, dataSupplier, metadataSupplier, mergePatchConsumer, valueAdapter);
	}

	@Override
	public String toString() {
		return "Vault [endpoint=" + endpoint + ", secretNames=" + Arrays.toString(secretNames) + "]";
	}

	/**
	 * Reads a secret using the Vault API.
	 * 
	 * @param secret secret name
	 * @return parsed secret
	 */
	JsonObject readSecret(String secret) {
		return IuException.unchecked(() -> {
			try {
				return IuHttp.send(dataUri(secret), this::authorize, IuHttp.READ_JSON_OBJECT).getJsonObject("data");
			} catch (HttpException e) {
				final var errorResponse = e.getResponse();
				if (errorResponse != null //
						&& errorResponse.statusCode() == 404)
					if (cubbyhole)
						return IuJson.object().build();
					else
						return IuJson.object().add("data", IuJson.object()).build();
				else
					throw e;
			}
		});
	}

	/**
	 * Creates a data URI for calling the Vault API.
	 * 
	 * @param secret secret name
	 * @return Vault API data {@link URI}
	 */
	URI dataUri(String secret) {
		if (!secret.matches("[\\w\\/\\-]+"))
			throw new IllegalArgumentException("invalid secret name");

		final var sb = new StringBuilder();
		sb.append(endpoint);
		sb.append('/');
		if (cubbyhole)
			sb.append(secret);
		else
			sb.append(URLEncoder.encode(secret, StandardCharsets.UTF_8));
		return URI.create(sb.toString());
	}

	private void approle(HttpRequest.Builder requestBuilder) {
		requestBuilder.timeout(LOGIN_TIMEOUT);
		final var payload = IuJson.object();
		payload.add("role_id", roleInfo);
		payload.add("secret_id", tokenInfo);
		requestBuilder.header("Content-Type", "application/json;charset=utf-8");
		requestBuilder.POST(BodyPublishers.ofString(payload.build().toString()));
	}

	private void kubeauth(HttpRequest.Builder requestBuilder) {
		requestBuilder.timeout(LOGIN_TIMEOUT);
		final String jwt = IuException.unchecked(() -> Files.readString(Path.of(tokenInfo), StandardCharsets.UTF_8));
		LOG.fine(roleInfo + " jwt length " + jwt.length());
		final var payload = IuJson.object();
		payload.add("jwt", jwt);
		payload.add("role", roleInfo);
		requestBuilder.header("Content-Type", "application/json;charset=utf-8");
		requestBuilder.POST(BodyPublishers.ofString(payload.build().toString()));
	}

	private void authorize(HttpRequest.Builder requestBuilder) {
		requestBuilder.header("X-Vault-Token", token());
	}

	/**
	 * Gets the token to send with a request, logging in first if there is none or
	 * it has expired.
	 *
	 * <p>
	 * Thread-safe: concurrent callers wait for a login in progress and send the
	 * token it obtains, rather than each logging in. A login request times out
	 * after {@link #LOGIN_TIMEOUT}, so a login endpoint that never responds holds
	 * up other callers no longer than that, and a caller waiting for a login in
	 * progress may be interrupted, failing without a token.
	 * </p>
	 *
	 * @return Vault token
	 * @throws IllegalStateException if interrupted while waiting for a login in
	 *                               progress, with the
	 *                               {@link InterruptedException} as its cause
	 */
	String token() {
		IuException.unchecked(tokenLock::lockInterruptibly);
		try {
			if (tokenExpires != null //
					&& Instant.now().isAfter(tokenExpires))
				token = null;

			if (token == null) {
				// Determine which authentication method to use
				final UnsafeConsumer<HttpRequest.Builder> authMethod;
				if (authType == AuthType.KUBERNETES)
					authMethod = this::kubeauth;
				else
					authMethod = this::approle;

				final var authResponse = IuException.unchecked( //
						() -> IuHttp.send(loginEndpoint, authMethod, IuHttp.READ_JSON_OBJECT) //
								.getJsonObject("auth"));

				tokenExpires = Instant.now().truncatedTo(ChronoUnit.SECONDS)
						.plusSeconds(authResponse.getInt("lease_duration", 0));
				token = authResponse.getString("client_token");
			}

			return token;
		} finally {
			tokenLock.unlock();
		}
	}

}
