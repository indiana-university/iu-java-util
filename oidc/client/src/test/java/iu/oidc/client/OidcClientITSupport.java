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

import java.util.logging.Level;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import edu.iu.IuRuntimeEnvironment;
import edu.iu.client.IuHttp;
import edu.iu.client.IuVault;
import edu.iu.config.IuConfig;
import edu.iu.crypt.WebKey;
import edu.iu.test.IuTestLogger;
import iu.oidc.client.config.IuOidcClient;
import iu.oidc.client.config.IuOidcClientReference;
import iu.oidc.client.config.IuOidcProvider;

class OidcClientITSupport implements BeforeAllCallback, BeforeEachCallback {

	static boolean isEnabled() {
		return IuVault.isConfigured() && IuRuntimeEnvironment.envOptional("it.oidc.provider") != null;
	}

	private static String providerName;
	private static String clientName;

	@Override
	public void beforeAll(ExtensionContext context) throws Exception {
		edu.iu.crypt.Init.init();
		iu.jwt.spi.Init.init();
		
		providerName = IuRuntimeEnvironment.env("it.oidc.provider");
		clientName = IuRuntimeEnvironment.env("it.oidc.client");

		IuConfig.registerInterface("provider", IuOidcProvider.class, IuVault.RUNTIME);
		IuConfig.registerInterface("client", IuOidcClient.class, IuVault.RUNTIME);
		IuConfig.registerInterface("key", WebKey.class, IuVault.RUNTIME);
		IuConfig.seal();
	}

	@Override
	public void beforeEach(ExtensionContext context) throws Exception {
		IuTestLogger.allow(IuHttp.class.getName(), Level.INFO);
	}

	static IuOidcClientReference clientRef() {
		return new IuOidcClientReference() {
			@Override
			public IuOidcProvider getProvider() {
				return IuConfig.load(IuOidcProvider.class, providerName);
			}

			@Override
			public IuOidcClient getClient() {
				return IuConfig.load(IuOidcClient.class, clientName);
			}
		};
	}

}
