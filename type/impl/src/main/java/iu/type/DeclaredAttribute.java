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
package iu.type;

import edu.iu.type.IuAttribute;

/**
 * Refines internal attribute return types.
 * 
 * @param <D> declaring type
 * @param <T> attribute type
 */
interface DeclaredAttribute<D, T> extends IuAttribute<D, T> {

	@Override
	TypeFacade<?, D> declaringType();

	@Override
	TypeFacade<?, T> type();

	/**
	 * Gets the attribute value without interceptors, for container use such as
	 * resource injection.
	 *
	 * @param o object
	 * @return attribute value
	 * @see MethodFacade#invoke(Object, Object...)
	 */
	T getDirect(Object o);

	/**
	 * Sets the attribute value without interceptors, for container use such as
	 * resource injection.
	 *
	 * @param o     object
	 * @param value attribute value
	 * @see MethodFacade#invoke(Object, Object...)
	 */
	void setDirect(Object o, T value);

	/**
	 * Determines if instances of a class override the method that writes this
	 * attribute.
	 *
	 * <p>
	 * Per the Jakarta EE platform rules for injection, a setter annotated with
	 * {@code @Resource} is not injected into an instance whose class overrides it,
	 * whether or not the override is annotated.
	 * </p>
	 *
	 * @param instanceClass runtime class of an instance
	 * @return true if the attribute is a property with a write method that
	 *         {@code instanceClass} overrides; always false for a field
	 * @see TypeUtils#isOverridden(java.lang.reflect.Method, Class)
	 */
	boolean isWriteOverridden(Class<?> instanceClass);

}
