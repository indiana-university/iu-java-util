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
package edu.iu.session;

import java.net.URI;

/**
 * This interface represents session object .
 */
public interface IuSession {

	/**
	 * Get session attributes
	 * 
	 * @param <T>  type
	 * @param type class
	 * @return attributes for the session
	 */
	<T> T getDetail(Class<T> type);

	/**
	 * Clear session attributes
	 * 
	 * @param type class
	 */
	void clearDetail(Class<?> type);

	/**
	 * Gets whether session object state change
	 * 
	 * @return true if session object state has change, otherwise false;
	 */
	default boolean isChanged() {
		return false;
	}

	/**
	 * Sets the {@code SameSite} attribute for the session cookie to
	 * {@code Strict} or {@code Lax}.
	 *
	 * @param strict {@code true} for {@code Strict}; {@code false} for
	 *               {@code Lax}
	 */
	void setStrict(boolean strict);

	/**
	 * Sets the {@code SameSite} attribute for the session cookie.
	 *
	 * <p>
	 * Use {@code Strict}, {@code Lax}, or {@code None}. A {@code null} value
	 * omits the attribute. Cookies with {@code SameSite=None} must also have the
	 * {@code Secure} attribute, which is always written with it, so this value
	 * should only be used with an HTTPS resource URI.
	 *
	 * @param sameSite {@code SameSite} attribute value, or {@code null} to omit
	 *                 the attribute
	 * @throws IllegalArgumentException if {@code sameSite} is anything but
	 *                                  {@code Strict}, {@code Lax}, {@code None},
	 *                                  or {@code null}
	 */
	void setSameSite(String sameSite);

	/**
	 * Get resource URI
	 * 
	 * @return resource URI
	 */
	URI getResourceUri();

}
