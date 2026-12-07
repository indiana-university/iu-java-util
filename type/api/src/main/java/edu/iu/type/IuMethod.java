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
package edu.iu.type;

/**
 * Represents a method reflected from the type erasure of a generic type.
 * 
 * @param <D> declaring type
 * @param <R> method return type
 */
public interface IuMethod<D, R> extends IuNamedElement<D>, IuExecutable<D, R> {

	/**
	 * Determines if this is a static method.
	 * 
	 * @return true if static; else false
	 */
	boolean isStatic();

	/**
	 * Gets the return type.
	 *
	 * @return return type
	 */
	IuType<?, R> returnType();

	/**
	 * Executes a method.
	 *
	 * <p>
	 * Runs the interceptors that apply to the method, unless the method is static,
	 * private, or a lifecycle callback (see {@link edu.iu.type}).
	 * </p>
	 *
	 * @param arguments argument values; when {@link #isStatic()} returns false, the
	 *                  first argument <em>must</em> be the instance to invoke the
	 *                  method on.
	 * @return return value
	 * @throws Exception If an exception occurs
	 */
	@Override
	R exec(Object... arguments) throws Exception;

	/**
	 * Determines if this is a public method.
	 *
	 * @return true if public; else false
	 */
	boolean isPublic();

}
