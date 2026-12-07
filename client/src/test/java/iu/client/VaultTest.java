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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.LogRecord;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.mockito.MockedStatic;
import org.mockito.MockedStatic.Verification;

import edu.iu.IdGenerator;
import edu.iu.IuRuntimeEnvironment;
import edu.iu.UnsafeConsumer;
import edu.iu.client.HttpException;
import edu.iu.client.IuHttp;
import edu.iu.client.IuHttpTestCase;
import edu.iu.client.IuJson;
import edu.iu.client.IuJsonAdapter;
import edu.iu.client.IuVaultKeyedValue;
import edu.iu.client.IuVaultSecret;
import jakarta.json.JsonObject;

@SuppressWarnings("javadoc")
public class VaultTest extends IuHttpTestCase {

	private MockedStatic<IuRuntimeEnvironment> mockRuntime;
	private Handler handler;

	@BeforeEach
	public void setup() {
		mockRuntime = mockStatic(IuRuntimeEnvironment.class);
		Vault.isConfigured();
		handler = mock(Handler.class);
		final var log = LogManager.getLogManager().getLogger(Vault.class.getName());
		log.setLevel(Level.CONFIG);
		log.setUseParentHandlers(false);
		log.addHandler(handler);
	}

	@AfterEach
	public void teardown() {
		mockRuntime.close();
		LogManager.getLogManager().getLogger(Vault.class.getName()).removeHandler(handler);
	}

	@Test
	public void testOfEmptyProperties() {
		assertNull(Vault.of(null, IuJsonAdapter::of));
	}

	@Test
	public void testOfPropertiesMissingEndpoint() {
		final var props = new Properties();
		final var e = assertThrows(NullPointerException.class, () -> Vault.of(props, IuJsonAdapter::of));
		assertEquals("Missing iu.vault.endpoint", e.getMessage());
	}

	@Test
	public void testOfPropertiesNoCache() {
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final Verification readVault = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(readVault).thenReturn(IuJson.object() //
					.add("data", IuJson.object() //
							.add("data", IuJson.object().add(key, value))) //
					.build());

			final var vs = vault.getSecret(secret);
			assertKeyedValue(vs, key, value, vault.get(key));
			assertKeyedValue(vs, key, value, vault.get(key));
			mockHttp.verify(readVault, times(3));
		}
	}

	@Test
	public void testRefreshableCacheUsesHalfCacheTtl() throws InterruptedException {
		final var key = IdGenerator.generateId();
		final var initialValue = IdGenerator.generateId();
		final var refreshedValue = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var cacheTtl = Duration.ofMillis(100L);
		final var cacheConfig = Vault.cacheConfiguration(cacheTtl);
		final var refreshStarted = new CountDownLatch(1);
		final var completeRefresh = new CountDownLatch(1);
		final var reads = new AtomicInteger();

		assertEquals(cacheTtl.dividedBy(2L), cacheConfig.getRefreshTtl());
		assertNull(Vault.cacheConfiguration(null).getRefreshTtl());

		final var vault = new Vault(endpoint, new String[] { secret }, token, false, IuJsonAdapter::of, cacheConfig,
				name -> {
					final var read = reads.incrementAndGet();
					if (read == 2) {
						refreshStarted.countDown();
						if (!completeRefresh.await(5L, TimeUnit.SECONDS))
							throw new AssertionError("timed out waiting to complete refresh");
					}
					return vaultResponse(false, key, read == 1 ? initialValue : refreshedValue, null, null, 1)
							.getJsonObject("data");
				});
		final var vaultSecret = vault.getSecret(secret);

		assertKeyedValue(vaultSecret, key, initialValue, vaultSecret.get(key, String.class));
		assertEquals(1, reads.get());

		Thread.sleep(cacheTtl.dividedBy(2L).plusMillis(25L).toMillis());
		assertKeyedValue(vaultSecret, key, initialValue, vaultSecret.get(key, String.class));
		assertTrue(refreshStarted.await(5L, TimeUnit.SECONDS));
		assertEquals(2, reads.get());

		completeRefresh.countDown();
		final var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
		do {
			final var value = vaultSecret.get(key, String.class);
			if (refreshedValue.equals(value.getValue())) {
				assertKeyedValue(vaultSecret, key, refreshedValue, value);
				return;
			}
			Thread.sleep(10L);
		} while (System.nanoTime() < deadline);

		assertEquals(refreshedValue, vaultSecret.get(key, String.class).getValue());
	}

	@Test
	public void testOfPropertiesWithCache() {
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", URI.create("test:/" + IdGenerator.generateId()).toString());
		props.setProperty("iu.vault.token", IdGenerator.generateId());
		props.setProperty("iu.vault.cacheTtl", "PT1S");

		final var vault = Vault.of(props, IuJsonAdapter::of);
		assertNotNull(vault);
		assertDoesNotThrow(vault::toString);
	}

	@Test
	public void testApproleWithCache() {
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", URI.create("test:/" + IdGenerator.generateId()).toString());
		props.setProperty("iu.vault.loginEndpoint", URI.create("test:/" + IdGenerator.generateId()).toString());
		props.setProperty("iu.vault.roleId", IdGenerator.generateId());
		props.setProperty("iu.vault.secretId", IdGenerator.generateId());
		props.setProperty("iu.vault.cacheTtl", "PT1S");

		assertNotNull(Vault.of(props, IuJsonAdapter::of));
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testReadSecretNotFound() {
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final var r = mock(HttpResponse.class);
			when(r.statusCode()).thenReturn(404);
			final var e = mock(HttpException.class);
			when(e.getResponse()).thenReturn(r);
			mockHttp.when(() -> IuHttp.send(any(URI.class), any(), any())).thenThrow(e);

			assertEquals(IuJson.object().add("data", IuJson.object()).build(), vault.readSecret(secret));
		}
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testReadSecretNotFoundCubbyhole() {
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);
		props.setProperty("iu.vault.cubbyhole", "true");

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final var r = mock(HttpResponse.class);
			when(r.statusCode()).thenReturn(404);
			final var e = mock(HttpException.class);
			when(e.getResponse()).thenReturn(r);
			mockHttp.when(() -> IuHttp.send(any(URI.class), any(), any())).thenThrow(e);

			assertEquals(IuJson.object().build(), vault.readSecret(secret));
		}
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testReadSecretServerError() {
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final var r = mock(HttpResponse.class);
			when(r.statusCode()).thenReturn(500);
			final var e = mock(HttpException.class);
			when(e.getResponse()).thenReturn(r);
			mockHttp.when(() -> IuHttp.send(any(URI.class), any(), any())).thenThrow(e);

			assertSame(e, assertThrows(IllegalStateException.class, () -> vault.readSecret(secret)).getCause());
		}
	}

	@Test
	public void testReadSecretConnectionFailure() {
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			// a pre-response HttpException reports no status code to inspect
			final var e = mock(HttpException.class);
			when(e.getResponse()).thenReturn(null);
			mockHttp.when(() -> IuHttp.send(any(URI.class), any(), any())).thenThrow(e);

			assertSame(e, assertThrows(IllegalStateException.class, () -> vault.readSecret(secret)).getCause());
		}
	}

	@Test
	public void testOfPropertiesWithNoAuthConfig() {
		final var endpoint = URI.create("test:" + IdGenerator.generateId());
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		final var e = assertThrows(NullPointerException.class, () -> Vault.of(props, IuJsonAdapter::of));
		assertEquals("Missing iu.vault.loginEndpoint or iu.vault.token", e.getMessage());
	}

	@Test
	public void testOfPropertiesWithNoRoleId() {
		final var endpoint = URI.create("test:" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:" + IdGenerator.generateId());
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		final var e = assertThrows(NullPointerException.class, () -> Vault.of(props, IuJsonAdapter::of));
		assertEquals("Missing iu.vault.roleId", e.getMessage());
	}

	@Test
	public void testOfPropertiesWithNoSecretId() {
		final var endpoint = URI.create("test:" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:" + IdGenerator.generateId());
		final var roleId = IdGenerator.generateId();
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		props.setProperty("iu.vault.roleId", roleId);
		final var e = assertThrows(NullPointerException.class, () -> Vault.of(props, IuJsonAdapter::of));
		assertEquals("Missing iu.vault.secretId", e.getMessage());
	}

	@Test
	public void testIsConfiguredNoEndpoint() {
		assertFalse(Vault.isConfigured());
	}

	@Test
	public void testIsConfiguredWithEndpoint() {
		final var endpoint = URI.create("test:" + IdGenerator.generateId());
		mockRuntime.when(() -> IuRuntimeEnvironment.envOptional(eq("iu.vault.endpoint"), any())).thenReturn(endpoint);
		assertTrue(Vault.isConfigured());
	}

	@Test
	public void testApprole() {
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:/" + IdGenerator.generateId());
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var roleId = IdGenerator.generateId();
		final var secretId = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.secrets", secret);
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		props.setProperty("iu.vault.roleId", roleId);
		props.setProperty("iu.vault.secretId", secretId);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class); //
				final var mockBodyPublishers = mockStatic(BodyPublishers.class)) {
			final var loginPayload = mock(BodyPublisher.class);
			mockBodyPublishers.when(() -> BodyPublishers.ofString(IuJson.object() //
					.add("role_id", roleId) //
					.add("secret_id", secretId) //
					.build().toString())).thenReturn(loginPayload);

			final Verification approle = () -> IuHttp.send(eq(loginEndpoint), argThat(a -> {
				final var rb = mock(HttpRequest.Builder.class);
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).timeout(Vault.LOGIN_TIMEOUT);
				verify(rb).header("Content-Type", "application/json;charset=utf-8");
				verify(rb).POST(loginPayload);
				return true;
			}), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(approle).thenReturn(IuJson.object() //
					.add("auth", IuJson.object() //
							.add("lease_duration", 2) //
							.add("client_token", token) //
					).build());
			final Verification read = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(read).thenReturn(IuJson.object() //
					.add("data", IuJson.object() //
							.add("data", IuJson.object().add(key, value))) //
					.build());

			final var vs = vault.getSecret(secret);
			mockHttp.verify(read);
			mockHttp.verify(approle);

			assertKeyedValue(vs, key, value, vault.get(key));
			assertKeyedValue(vs, key, value, vault.get(key));
			mockHttp.verify(read, times(3));
			mockHttp.verify(approle);

			assertDoesNotThrow(() -> Thread.sleep(2000L));
			assertKeyedValue(vs, key, value, vault.get(key));
			mockHttp.verify(approle, times(2));
			mockHttp.verify(read, times(4));
		}
	}

	@Test
	public void testConcurrentRequestWaitsForLogin() throws Exception {
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:/" + IdGenerator.generateId());
		final var token = IdGenerator.generateId();
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.secrets", IdGenerator.generateId());
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		props.setProperty("iu.vault.roleId", IdGenerator.generateId());
		props.setProperty("iu.vault.secretId", IdGenerator.generateId());
		final var vault = Vault.of(props, IuJsonAdapter::of);

		// static mocks are thread-local: the waiter has no mocked login to fall back
		// on, so it reads a token only by waiting for the one in progress
		final var waiterToken = new AtomicReference<String>();
		final var waiterError = new AtomicReference<Throwable>();
		final var waiter = new Thread(() -> {
			try {
				waiterToken.set(vault.token());
			} catch (Throwable e) {
				waiterError.set(e);
			}
		});

		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final Verification login = () -> IuHttp.send(eq(loginEndpoint), any(), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(login).thenAnswer(a -> {
				waiter.start();
				final var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
				while (waiter.getState() != Thread.State.WAITING) {
					assertTrue(System.nanoTime() < deadline, "waiter did not block on the login in progress");
					Thread.onSpinWait();
				}
				return IuJson.object() //
						.add("auth", IuJson.object() //
								.add("lease_duration", 60) //
								.add("client_token", token) //
						).build();
			});

			assertEquals(token, vault.token());
			waiter.join(5000L);
			assertFalse(waiter.isAlive());
			mockHttp.verify(login);
		}

		assertNull(waiterError.get());
		assertEquals(token, waiterToken.get());
	}

	@Test
	public void testWaiterInterruptedDuringStalledLogin() throws Exception {
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:/" + IdGenerator.generateId());
		final var token = IdGenerator.generateId();
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.secrets", IdGenerator.generateId());
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		props.setProperty("iu.vault.roleId", IdGenerator.generateId());
		props.setProperty("iu.vault.secretId", IdGenerator.generateId());
		final var vault = Vault.of(props, IuJsonAdapter::of);

		final var waiterToken = new AtomicReference<String>();
		final var waiterError = new AtomicReference<Throwable>();
		final var waiter = new Thread(() -> {
			try {
				waiterToken.set(vault.token());
			} catch (Throwable e) {
				waiterError.set(e);
			}
		});

		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final Verification login = () -> IuHttp.send(eq(loginEndpoint), any(), eq(IuHttp.READ_JSON_OBJECT));
			// the login stalls until the waiter blocked behind it has given up
			mockHttp.when(login).thenAnswer(a -> {
				waiter.start();
				final var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
				while (waiter.getState() != Thread.State.WAITING) {
					assertTrue(System.nanoTime() < deadline, "waiter did not block on the login in progress");
					Thread.onSpinWait();
				}
				waiter.interrupt();
				waiter.join(5000L);
				assertFalse(waiter.isAlive(), "waiter was not released by interrupt");
				return IuJson.object() //
						.add("auth", IuJson.object() //
								.add("lease_duration", 60) //
								.add("client_token", token) //
						).build();
			});

			assertEquals(token, vault.token());
			mockHttp.verify(login);
		}

		assertNull(waiterToken.get());
		final var error = assertInstanceOf(IllegalStateException.class, waiterError.get());
		assertInstanceOf(InterruptedException.class, error.getCause());
	}

	@Test
	public void testKubernetesAuthWithDefaultTokenPath() throws Exception {
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:/" + IdGenerator.generateId());
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var kubeRole = IdGenerator.generateId();
		final var jwt = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var tokenPath = "/var/run/secrets/tokens/vault-jwt";

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.secrets", secret);
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		props.setProperty("iu.vault.kubeRole", kubeRole);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class); //
				final var mockBodyPublishers = mockStatic(BodyPublishers.class); //
				final var mockFiles = mockStatic(java.nio.file.Files.class)) {
			
			mockFiles.when(() -> java.nio.file.Files.readString(
					eq(java.nio.file.Path.of(tokenPath)), eq(StandardCharsets.UTF_8)))
					.thenReturn(jwt);

			final var loginPayload = mock(BodyPublisher.class);
			mockBodyPublishers.when(() -> BodyPublishers.ofString(IuJson.object() //
					.add("jwt", jwt) //
					.add("role", kubeRole) //
					.build().toString())).thenReturn(loginPayload);

			final Verification kubeauth = () -> IuHttp.send(eq(loginEndpoint), argThat(a -> {
				final var rb = mock(HttpRequest.Builder.class);
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).timeout(Vault.LOGIN_TIMEOUT);
				verify(rb).header("Content-Type", "application/json;charset=utf-8");
				verify(rb).POST(loginPayload);
				return true;
			}), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(kubeauth).thenReturn(IuJson.object() //
					.add("auth", IuJson.object() //
							.add("lease_duration", 2) //
							.add("client_token", token) //
					).build());
			final Verification read = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(read).thenReturn(IuJson.object() //
					.add("data", IuJson.object() //
							.add("data", IuJson.object().add(key, value))) //
					.build());

			final var vs = vault.getSecret(secret);
			mockHttp.verify(read);
			mockHttp.verify(kubeauth);

			assertKeyedValue(vs, key, value, vault.get(key));
			assertKeyedValue(vs, key, value, vault.get(key));
			mockHttp.verify(read, times(3));
			mockHttp.verify(kubeauth);

			assertDoesNotThrow(() -> Thread.sleep(2000L));
			assertKeyedValue(vs, key, value, vault.get(key));
			mockHttp.verify(kubeauth, times(2));
			mockHttp.verify(read, times(4));
		}
	}

	@Test
	public void testKubernetesAuthWithCustomTokenPath() throws Exception {
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var loginEndpoint = URI.create("test:/" + IdGenerator.generateId());
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var kubeRole = IdGenerator.generateId();
		final var jwt = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var customTokenPath = "/custom/path/to/token";

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.secrets", secret);
		props.setProperty("iu.vault.loginEndpoint", loginEndpoint.toString());
		props.setProperty("iu.vault.kubeRole", kubeRole);
		props.setProperty("iu.vault.tokenPath", customTokenPath);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class); //
				final var mockBodyPublishers = mockStatic(BodyPublishers.class); //
				final var mockFiles = mockStatic(java.nio.file.Files.class)) {
			
			mockFiles.when(() -> java.nio.file.Files.readString(
					eq(java.nio.file.Path.of(customTokenPath)), eq(StandardCharsets.UTF_8)))
					.thenReturn(jwt);

			final var loginPayload = mock(BodyPublisher.class);
			mockBodyPublishers.when(() -> BodyPublishers.ofString(IuJson.object() //
					.add("jwt", jwt) //
					.add("role", kubeRole) //
					.build().toString())).thenReturn(loginPayload);

			final Verification kubeauth = () -> IuHttp.send(eq(loginEndpoint), argThat(a -> {
				final var rb = mock(HttpRequest.Builder.class);
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).timeout(Vault.LOGIN_TIMEOUT);
				verify(rb).header("Content-Type", "application/json;charset=utf-8");
				verify(rb).POST(loginPayload);
				return true;
			}), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(kubeauth).thenReturn(IuJson.object() //
					.add("auth", IuJson.object() //
							.add("lease_duration", 3600) //
							.add("client_token", token) //
					).build());
			final Verification read = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));
			mockHttp.when(read).thenReturn(IuJson.object() //
					.add("data", IuJson.object() //
							.add("data", IuJson.object().add(key, value))) //
					.build());

			final var vs = vault.getSecret(secret);
			mockHttp.verify(read);
			mockHttp.verify(kubeauth);

			assertKeyedValue(vs, key, value, vault.get(key));
			assertKeyedValue(vs, key, value, vault.get(key));
			mockHttp.verify(read, times(3));
			mockHttp.verify(kubeauth);
		}
	}

	@Test
	public void testGetWithoutSecretsConfigured() {
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		assertThrows(UnsupportedOperationException.class, () -> vault.get(IdGenerator.generateId()));
	}

	@Test
	public void testGetWithInvalidKey() {
		final var key = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final Verification readVault = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(readVault).thenReturn(IuJson.object() //
					.add("data", IuJson.object() //
							.add("data", IuJson.object())) //
					.build());

			assertNull(vault.get(key));
		}
	}

	@Test
	public void testGetSecretThenSetWithoutCache() {
		assertGetSecretThenSet(null, false);
	}

	@Test
	public void testGetSecretThenSetWithCache() {
		assertGetSecretThenSet("PT15S", true);
	}

	@Test
	public void testDataUriInvalidSecret() {
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		assertThrows(IllegalArgumentException.class, () -> vault.dataUri("foo\fbar").toString());
	}

	@Test
	public void testDataUriKV2() {
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		assertEquals(endpoint + "/foo%2Fbar", vault.dataUri("foo/bar").toString());
	}

	@Test
	public void testDataUriCubbyhole() {
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.cubbyhole", "true");

		final var vault = Vault.of(props, IuJsonAdapter::of);
		assertEquals(endpoint + "/foo/bar", vault.dataUri("foo/bar").toString());
	}

	@SuppressWarnings("unchecked")
	@Test
	public void testCubbyholeNotFoundThenSet() {
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.cubbyhole", "true");

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class); //
				final var mockBodyPublishers = mockStatic(BodyPublishers.class)) {
			final Verification readVault = () -> IuHttp.send(eq(vault.dataUri(secret)), argThat(a -> {
				class Box {
					boolean post;
				}
				final var box = new Box();
				final var rb = mock(HttpRequest.Builder.class);
				when(rb.POST(any())).then(b -> {
					box.post = true;
					return rb;
				});
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).header("X-Vault-Token", token);
				return !box.post;
			}), eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(readVault).thenReturn( //
					IuJson.object() //
							.add("data", IuJson.object()) //
							.build(), // equivalent to 404 error handler
					IuJson.object() //
							.add("data", IuJson.object() //
									.add(key, value)) //
							.build());

			final var postPayloadJson = IuJson.object().add(key, value).build().toString();
			final var postPayload = mock(BodyPublisher.class);
			mockBodyPublishers.when(() -> BodyPublishers.ofString(postPayloadJson)).thenReturn(postPayload);

			mockHttp.when(() -> IuHttp.validate(any(), any())).thenCallRealMethod();
			mockHttp.when(() -> IuHttp.expectStatus(anyInt())).thenCallRealMethod();
			final Verification postVault = () -> IuHttp.send(eq(vault.dataUri(secret)), argThat(a -> {
				class Box {
					boolean post;
				}
				final var box = new Box();
				final var rb = mock(HttpRequest.Builder.class);
				when(rb.POST(any())).then(b -> {
					box.post = true;
					return rb;
				});
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).header("X-Vault-Token", token);
				if (box.post)
					verify(rb).POST(postPayload);

				return box.post;
			}), argThat(a -> {
				final var r = mock(HttpResponse.class);
				when(r.statusCode()).thenReturn(204);
				assertDoesNotThrow(() -> a.apply(r));
				return true;
			}));

			mockHttp.when(postVault).thenReturn(IuJson.object() //
					.build());

			final var vs = vault.getSecret(secret);
			assertNull(vs.get(key, String.class));
			assertNull(vs.getMetadata());
			mockHttp.verify(readVault);

			vs.set(key, value, String.class);
			verify(handler).publish(log(Level.CONFIG, "vault:set:" + endpoint + "/" + secret + ":[" + key + "]"));

			mockHttp.verify(postVault);
			mockHttp.verify(readVault, times(2));
			assertKeyedValue(vs, key, value, vs.get(key, String.class));

			vs.set(key, null, String.class);
			verify(handler).publish(log(Level.CONFIG, "vault:delete:" + endpoint + "/" + secret + ":[" + key + "]"));
			mockHttp.verify(() -> IuHttp.send(eq(vault.dataUri(secret)), argThat(a -> {
				class Box {
					boolean delete;
				}
				final var box = new Box();
				final var rb = mock(HttpRequest.Builder.class);
				when(rb.DELETE()).then(b -> {
					box.delete = true;
					return rb;
				});
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).header("X-Vault-Token", token);

				return box.delete;
			}), argThat(a -> {
				final var r = mock(HttpResponse.class);
				when(r.statusCode()).thenReturn(204);
				assertDoesNotThrow(() -> a.apply(r));
				return true;
			})));
		}
	}

	private static LogRecord log(Level level, String message) {
		return argThat(new ArgumentMatcher<LogRecord>() {
			@Override
			public boolean matches(LogRecord a) {
				return level.equals(a.getLevel()) //
						&& message.equals(a.getMessage());
			}

			@Override
			public String toString() {
				return level + " " + message;
			}
		});
	}

	@Test
	public void testGetManaged() {
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var secretName = IdGenerator.generateId();
		final var secret = "managed/" + secretName;
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", secret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class); //
				final var mockBodyPublishers = mockStatic(BodyPublishers.class)) {
			final Verification readVault = () -> IuHttp.send(eq(vault.dataUri(secret)), argThat(a -> {
				class Box {
					boolean post;
				}
				final var box = new Box();
				final var rb = mock(HttpRequest.Builder.class);
				when(rb.POST(any())).then(b -> {
					box.post = true;
					return rb;
				});
				assertDoesNotThrow(() -> a.accept(rb));
				verify(rb).header("X-Vault-Token", token);
				return !box.post;
			}), eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(readVault).thenReturn( //
					IuJson.object() //
							.add("data", IuJson.object() //
									.add("data", IuJson.object() //
											.add(key, value))) //
							.build());

			final var vs = vault.getSecret(secret);
			assertKeyedValue(vs, key, value, vs.get(key, String.class));
	
			final var list = vault.list().iterator();
			assertTrue(list.hasNext());
			assertKeyedValue(vs, key, value, Object.class, list.next());

			mockHttp.verify(readVault, times(2));
		}
	}

	@Test
	public void testListUnsupported() {
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());
		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		assertThrows(UnsupportedOperationException.class, vault::list);
	}

	@Test
	public void testListKeepsFirstValueForDuplicateKey() {
		final var key = IdGenerator.generateId();
		final var firstValue = IdGenerator.generateId();
		final var secondValue = IdGenerator.generateId();
		final var firstSecret = IdGenerator.generateId();
		final var secondSecret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		props.setProperty("iu.vault.secrets", firstSecret + "," + secondSecret);

		final var vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class)) {
			final Verification readFirst = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(firstSecret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));
			final Verification readSecond = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secondSecret, StandardCharsets.UTF_8))),
					withToken(token), eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(readFirst).thenReturn(IuJson.object() //
					.add("data", IuJson.object().add("data", IuJson.object().add(key, firstValue))) //
					.build());
			mockHttp.when(readSecond).thenReturn(IuJson.object() //
					.add("data", IuJson.object().add("data", IuJson.object().add(key, secondValue))) //
					.build());

			final var values = vault.list().iterator();
			assertTrue(values.hasNext());
			assertEquals(firstValue, values.next().getValue());
			assertFalse(values.hasNext());
			mockHttp.verify(readFirst);
			mockHttp.verify(readSecond);
		}
	}

	@SuppressWarnings("unchecked")
	private void assertGetSecretThenSet(String ttl, boolean cubbyhole) {
		final var key = IdGenerator.generateId();
		final var value = IdGenerator.generateId();
		final var updatedValue = IdGenerator.generateId();
		final var anotherKey = IdGenerator.generateId();
		final var anotherValue = IdGenerator.generateId();
		final var version = ThreadLocalRandom.current().nextInt(10, 30);
		final var secret = IdGenerator.generateId();
		final var token = IdGenerator.generateId();
		final var endpoint = URI.create("test:/" + IdGenerator.generateId());

		final var props = new Properties();
		props.setProperty("iu.vault.endpoint", endpoint.toString());
		props.setProperty("iu.vault.token", token);
		if (ttl != null)
			props.setProperty("iu.vault.cacheTtl", ttl);
		if (cubbyhole)
			props.setProperty("iu.vault.cubbyhole", "true");

		final var cached = ttl != null;
		final var initialResponse = vaultResponse(cubbyhole, key, value, anotherKey, anotherValue, version);
		final var updatedResponse = vaultResponse(cubbyhole, key, updatedValue, anotherKey, anotherValue, version + 1);
		final Vault vault;
		if (cached)
			vault = new Vault(endpoint, null, token, cubbyhole, IuJsonAdapter::of,
					Vault.cacheConfiguration(Duration.parse(ttl)), a -> initialResponse.getJsonObject("data"));
		else
			vault = Vault.of(props, IuJsonAdapter::of);
		try (final var mockHttp = mockStatic(IuHttp.class); //
				final var mockBodyPublishers = mockStatic(BodyPublishers.class)) {
			final Verification readVault = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))), argThat(a -> {
						class Box {
							boolean post;
						}
						final var box = new Box();
						final var rb = mock(HttpRequest.Builder.class);
						when(rb.POST(any())).then(b -> {
							box.post = true;
							return rb;
						});
						assertDoesNotThrow(() -> a.accept(rb));
						verify(rb).header("X-Vault-Token", token);
						return !box.post;
					}), eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(readVault).thenReturn(cached ? updatedResponse : initialResponse, updatedResponse);

			final var postPayloadBuilder = IuJson.object();
			if (cubbyhole)
				postPayloadBuilder //
						.add(key, updatedValue) //
						.add(anotherKey, anotherValue);
			else
				postPayloadBuilder //
						.add("options", IuJson.object() //
								.add("cas", version))
						.add("data", IuJson.object() //
								.add(key, updatedValue) //
								.add(anotherKey, anotherValue));

			final var postPayloadJson = postPayloadBuilder.build().toString();

			final var postPayload = mock(BodyPublisher.class);
			mockBodyPublishers.when(() -> BodyPublishers.ofString(postPayloadJson)).thenReturn(postPayload);

			mockHttp.when(() -> IuHttp.validate(any(), any())).thenCallRealMethod();
			mockHttp.when(() -> IuHttp.expectStatus(anyInt())).thenCallRealMethod();
			final Verification postVault = () -> IuHttp.send(
					eq(URI.create(endpoint + "/" + URLEncoder.encode(secret, StandardCharsets.UTF_8))), argThat(a -> {
						class Box {
							boolean post;
						}
						final var box = new Box();
						final var rb = mock(HttpRequest.Builder.class);
						when(rb.POST(any())).then(b -> {
							box.post = true;
							return rb;
						});
						assertDoesNotThrow(() -> a.accept(rb));
						verify(rb).header("X-Vault-Token", token);
						if (box.post)
							verify(rb).POST(postPayload);

						return box.post;
					}), cubbyhole ? argThat(a -> {
						final var r = mock(HttpResponse.class);
						when(r.statusCode()).thenReturn(204);
						assertDoesNotThrow(() -> a.apply(r));
						return true;
					}) : eq(IuHttp.READ_JSON_OBJECT));

			mockHttp.when(postVault).thenReturn(cubbyhole ? null : IuJson.object().build());

			final var vs = vault.getSecret(secret);
			assertKeyedValue(vs, key, value, vs.get(key, String.class));
			if (cubbyhole)
				assertNull(vs.getMetadata());
			else
				assertEquals(version, vs.getMetadata().getVersion());
			if (!cached)
				mockHttp.verify(readVault);

			vs.set(key, updatedValue, String.class);
			verify(handler).publish(argThat(a -> {
				assertEquals(Level.CONFIG, a.getLevel());
				assertEquals("vault:set:" + endpoint + "/" + secret + ":[" + key + "]", a.getMessage());
				return true;
			}));

			mockHttp.verify(postVault);
			mockHttp.verify(readVault, times(cached ? 1 : 2));
			assertKeyedValue(vs, key, updatedValue, vs.get(key, String.class));
			if (!cubbyhole)
				assertEquals(version + 1, vs.getMetadata().getVersion());
		}
	}

	private static JsonObject vaultResponse(boolean cubbyhole, String key, String value, String anotherKey,
			String anotherValue, int version) {
		final var data = IuJson.object().add(key, value);
		if (anotherKey != null)
			data.add(anotherKey, anotherValue);

		if (cubbyhole)
			return IuJson.object().add("data", data).build();

		return IuJson.object().add("data", IuJson.object() //
				.add("metadata", IuJson.object().add("version", version)) //
				.add("data", data)) //
				.build();
	}

	private void assertKeyedValue(IuVaultSecret vs, String key, String value, IuVaultKeyedValue<?> keyedValue) {
		assertKeyedValue(vs, key, value, String.class, keyedValue);
	}

	private void assertKeyedValue(IuVaultSecret vs, String key, String value, Class<?> type,
			IuVaultKeyedValue<?> keyedValue) {
		assertEquals(vs, keyedValue.getSecret());
		assertEquals(key, keyedValue.getKey());
		assertEquals(value, keyedValue.getValue());
		assertEquals(type, keyedValue.getType());
	}

	private UnsafeConsumer<HttpRequest.Builder> withToken(String token) {
		return argThat(a -> {
			final var rb = mock(HttpRequest.Builder.class);
			assertDoesNotThrow(() -> a.accept(rb));
			verify(rb).header("X-Vault-Token", token);
			return true;
		});
	}

}
