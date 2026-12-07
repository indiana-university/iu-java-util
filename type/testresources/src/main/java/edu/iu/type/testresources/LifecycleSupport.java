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
package edu.iu.type.testresources;

import java.util.ArrayList;
import java.util.List;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Lifecycle callbacks across a three-level class hierarchy.
 */
@SuppressWarnings({ "javadoc", "unused" })
public class LifecycleSupport {

	public static final List<String> LOG = new ArrayList<>();

	public interface Callbacks {
		// declared by an interface: not a lifecycle callback
		@PreDestroy
		default void interfaceDestroy() {
			LOG.add("interface destroy");
		}

		// not members of implementing classes
		private void hidden() {
		}

		static void utility() {
		}
	}

	public static class Top implements Callbacks {
		@PostConstruct
		private void init() {
			LOG.add("top init");
		}

		@PreDestroy
		private void destroy() {
			LOG.add("top destroy");
		}

		// overridden without the annotation: not invoked
		@PreDestroy
		protected void overridden() {
			LOG.add("top overridden");
		}
	}

	public static class Middle extends Top {
		@PostConstruct
		private void init() {
			LOG.add("middle init");
		}

		@PreDestroy
		private void destroy() {
			LOG.add("middle destroy");
		}

		@Override
		protected void overridden() {
			LOG.add("middle overridden");
		}
	}

	public static class Bottom extends Middle {
		@PostConstruct
		private void init() {
			LOG.add("bottom init");
		}

		@PreDestroy
		private void destroy() {
			LOG.add("bottom destroy");
		}

		// static: not a lifecycle callback
		@PreDestroy
		static void staticDestroy() {
			LOG.add("static destroy");
		}
	}

}
