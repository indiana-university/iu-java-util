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
package edu.iu.jdbc.pool;

import java.util.logging.Level;

import javax.sql.ConnectionPoolDataSource;
import javax.sql.XADataSource;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.postgresql.ds.PGConnectionPoolDataSource;
import org.postgresql.xa.PGXADataSource;

import edu.iu.IuRuntimeEnvironment;
import edu.iu.test.IuTestLogger;

@SuppressWarnings({ "javadoc", "exports" })
public class TestDatabase implements BeforeAllCallback, BeforeEachCallback {

	static ConnectionPoolDataSource dataSource;
	static XADataSource xaDataSource;

	@Override
	public void beforeAll(ExtensionContext context) throws Exception {
		final var dataSource = new PGConnectionPoolDataSource();
		dataSource.setUrl("jdbc:postgresql://" + IuRuntimeEnvironment.env("postgres.host") + ":"
				+ IuRuntimeEnvironment.env("postgres.port") + "/postgres");
		dataSource.setUser("postgres");
		dataSource.setPassword(IuRuntimeEnvironment.env("postgres.password"));
		TestDatabase.dataSource = dataSource;

		final var xaDataSource = new PGXADataSource();
		xaDataSource.setUrl("jdbc:postgresql://" + IuRuntimeEnvironment.env("postgres.host") + ":"
				+ IuRuntimeEnvironment.env("postgres.port") + "/postgres");
		xaDataSource.setUser("postgres");
		xaDataSource.setPassword(IuRuntimeEnvironment.env("postgres.password"));
		TestDatabase.xaDataSource = xaDataSource;
	}

	@Override
	public void beforeEach(ExtensionContext context) throws Exception {
		IuTestLogger.allow("org.postgresql", Level.FINE);
	}

}