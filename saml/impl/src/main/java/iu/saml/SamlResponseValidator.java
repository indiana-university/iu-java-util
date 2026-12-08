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
package iu.saml;

import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.logging.Logger;

import org.opensaml.saml.common.assertion.AssertionValidationException;
import org.opensaml.saml.common.assertion.ValidationContext;
import org.opensaml.saml.common.assertion.ValidationResult;
import org.opensaml.saml.saml2.assertion.SAML20AssertionValidator;
import org.opensaml.saml.saml2.assertion.SAML2AssertionValidationParameters;
import org.opensaml.saml.saml2.assertion.impl.AudienceRestrictionConditionValidator;
import org.opensaml.saml.saml2.core.Assertion;
import org.opensaml.saml.saml2.core.EncryptedAssertion;
import org.opensaml.saml.saml2.core.Response;
import org.opensaml.saml.saml2.core.SubjectConfirmation;
import org.opensaml.saml.saml2.encryption.Decrypter;
import org.opensaml.saml.security.impl.SAMLSignatureProfileValidator;
import org.opensaml.security.SecurityException;
import org.opensaml.security.credential.Credential;
import org.opensaml.security.x509.BasicX509Credential;
import org.opensaml.xmlsec.SignatureValidationParameters;
import org.opensaml.xmlsec.encryption.support.InlineEncryptedKeyResolver;
import org.opensaml.xmlsec.keyinfo.KeyInfoCredentialResolver;
import org.opensaml.xmlsec.keyinfo.impl.StaticKeyInfoCredentialResolver;
import org.opensaml.xmlsec.signature.support.SignatureException;
import org.opensaml.xmlsec.signature.support.SignatureValidationParametersCriterion;
import org.opensaml.xmlsec.signature.support.impl.ExplicitKeySignatureTrustEngine;

import edu.iu.IuIterable;
import edu.iu.IuObject;
import edu.iu.crypt.WebKey;
import edu.iu.saml.IuSamlAssertion;
import iu.saml.config.IuSamlServiceProviderMetadata;
import net.shibboleth.shared.resolver.CriteriaSet;

/**
 * Encapsulates interactions with OpenSAML for handling IDP-issued responses.
 */
class SamlResponseValidator {

	private static final Logger LOG = Logger.getLogger(SamlResponseValidator.class.getName());

	private final IuSamlServiceProviderMetadata config;
	private final SAMLSignatureProfileValidator signatureProfileValidator;
	private final ExplicitKeySignatureTrustEngine trustEngine;
	private final SAML20AssertionValidator assertionValidator;
	private final Map<String, Object> staticParameters;
	private final Decrypter decrypter;

	/**
	 * Constructor
	 * 
	 * @param postUri     HTTP POST binding URI
	 * @param entityId    entity ID of the IDP that issued the response; must be
	 *                    one of the configured IDP entity IDs, and every
	 *                    assertion must name it as issuer
	 * @param sessionId   expected session ID
	 * @param remoteAddr  remote address
	 * @param config      supplies {@link IuSamlServiceProviderMetadata}
	 * @param trustEngine trust engine for verifying response and assertion
	 *                    signatures, with keys published by entityId
	 * @throws NullPointerException     if entityId is null
	 * @throws IllegalArgumentException if entityId is not a configured IDP
	 */
	SamlResponseValidator(URI postUri, String entityId, String sessionId, InetAddress remoteAddr,
			IuSamlServiceProviderMetadata config, ExplicitKeySignatureTrustEngine trustEngine) {
		this.config = config;
		this.trustEngine = trustEngine;

		// trustEngine holds only the keys entityId publishes, so it must be a
		// configured IdP, and every assertion must be issued by the same entity
		IuObject.require(Objects.requireNonNull(entityId, "Missing IDP entity ID"),
				id -> IuIterable.contains(config.getIdentityProviderEntityIds(), id),
				"IDP entity ID is not a configured identity provider");

		signatureProfileValidator = new SAMLSignatureProfileValidator();

		final var allowedRange = config.getAllowedRange();
		assertionValidator = createAssertionValidator(signatureProfileValidator, trustEngine,
				new IuSubjectConfirmationValidator(allowedRange, config.isFailOnAddressMismatch()));

		staticParameters = createStaticParameters(config.getServiceProviderEntityId(), sessionId, postUri,
				remoteAddr, entityId);

		decrypter = getDecrypter(config.getIdentity());

		LOG.fine("SamlResponseValidator spEntityId: " + config.getServiceProviderEntityId() + "; postUri: "
				+ postUri.toString() + "; allowedRange: " + allowedRange + "; staticParams: " + staticParameters);
	}

	/**
	 * Creates an {@link SAML20AssertionValidator}
	 * 
	 * @param signatureProfileValidator    {@link SAMLSignatureProfileValidator}
	 * @param trustEngine                  {@link ExplicitKeySignatureTrustEngine}
	 * @param subjectConfirmationValidator {@link IuSubjectConfirmationValidator}
	 * @return {@link SAML20AssertionValidator}
	 */
	static SAML20AssertionValidator createAssertionValidator(SAMLSignatureProfileValidator signatureProfileValidator,
			ExplicitKeySignatureTrustEngine trustEngine, IuSubjectConfirmationValidator subjectConfirmationValidator) {
		return new SAML20AssertionValidator( //
				Set.of(new AudienceRestrictionConditionValidator()), //
				Set.of(subjectConfirmationValidator), //
				Collections.emptySet(), null, trustEngine, signatureProfileValidator);
	}

	/**
	 * Creates the static {@link ValidationContext} parameters each assertion is
	 * validated with.
	 *
	 * @param spEntityId   service provider entity ID
	 * @param sessionId    expected session ID
	 * @param postUri      HTTP POST binding URI
	 * @param remoteAddr   remote address
	 * @param issuer       IDP entity ID that issued the response; every
	 *                     assertion must name the same issuer, since the
	 *                     response signature from that entity is what vouches
	 *                     for assertions that aren't signed independently
	 * @return static validation parameters
	 */
	static Map<String, Object> createStaticParameters(String spEntityId, String sessionId, URI postUri,
			InetAddress remoteAddr, String issuer) {
		final Map<String, Object> staticParams = new LinkedHashMap<>();
		staticParams.put(SAML2AssertionValidationParameters.COND_VALID_AUDIENCES, Set.of(spEntityId));
		staticParams.put(SAML2AssertionValidationParameters.SC_VALID_IN_RESPONSE_TO, sessionId);
		staticParams.put(SAML2AssertionValidationParameters.SC_VALID_RECIPIENTS, Set.of(postUri.toString()));
		staticParams.put(SAML2AssertionValidationParameters.SC_VALID_ADDRESSES, Set.of(remoteAddr));
		staticParams.put(SAML2AssertionValidationParameters.VALID_ISSUERS, Set.of(issuer));
		staticParams.put(SAML2AssertionValidationParameters.SIGNATURE_REQUIRED, false);
		return Collections.unmodifiableMap(staticParams);
	}

	/**
	 * Gets a {@link Decrypter} for deciphering encrypted SAML Response and
	 * Assertion content.
	 * 
	 * @param identity SAML SP {@link WebKey}
	 * @return {@link Decrypter}
	 */
	static Decrypter getDecrypter(WebKey identity) {
		List<Credential> certs = new ArrayList<>();
		certs.add(new BasicX509Credential(identity.getCertificateChain()[0], identity.getPrivateKey()));
		KeyInfoCredentialResolver keyInfoResolver = new StaticKeyInfoCredentialResolver(certs);

		final var decrypter = new Decrypter(null, keyInfoResolver, new InlineEncryptedKeyResolver());
		// https://stackoverflow.com/questions/22672416/org-opensaml-xml-validation-validationexception-apache-xmlsec-idresolver-could
		// https://stackoverflow.com/questions/24364686/saml-2-0-decrypting-encryptedassertion-removes-a-namespace-declaration
		decrypter.setRootInNewDocument(true);
		return decrypter;
	}

	/**
	 * Validates a parsed SAML response (entry point).
	 * 
	 * @param response parsed SAML response
	 * @return Verified {@link SamlPrincipal} if the response and signature are
	 *         valid, subject confirmation verification checks pass, and the
	 *         response contains at least one potentially encrypted assertion that
	 *         includes an authentication statement, conditions, and principal name
	 *         attribute
	 * @throws Exception if any verification steps fail
	 */
	SamlPrincipal validate(Response response) throws Exception {
		final var issueInstant = response.getIssueInstant();

		LOG.fine(() -> "saml:pre-validate\n" + XmlDomUtil.getContent(response.getDOM()));

		validateSignature(response);
		final var samlAssertions = validateAssertions(response);
		final var authnAssertion = IuIterable.select(samlAssertions, a -> a.getAuthnInstant() != null);

		final var authnAuthority = authnAssertion.getAuthnAuthority();
		final var authnInstant = authnAssertion.getAuthnInstant();
		final var principalNameAttribute = config.getPrincipalNameAttribute();
		final var principalName = Objects.requireNonNull( //
				authnAssertion.getAttributes().get(principalNameAttribute), //
				principalNameAttribute);

		final var issuer = response.getIssuer().getValue();
		final var maxExpires = authnInstant.plus(config.getAuthenticatedSessionTimeout());
		final var notOnOrAfter = authnAssertion.getNotOnOrAfter();
		final var expires = notOnOrAfter == null ? maxExpires : notOnOrAfter;
		if (expires.isAfter(maxExpires))
			throw new IllegalStateException("authnAssertion expiration time must be no later than " + maxExpires);

		LOG.fine(() -> "saml:post-validate:" + principalName + ":" + authnAuthority + " @" + authnInstant + "; issuer: "
				+ issuer + " @" + issueInstant + ", expires " + expires + "; assertions: " + samlAssertions);

		return new SamlPrincipal(principalName, authnAuthority, authnInstant, expires, samlAssertions);
	}

	/**
	 * Validates the signature of a response
	 * 
	 * @param response {@link Response}
	 * @throws SecurityException  from trustEngine
	 * @throws SignatureException from signatureProfileValidator
	 */
	void validateSignature(Response response) throws SecurityException, SignatureException {
		SignatureValidationParameters vparam = new SignatureValidationParameters();
		vparam.setSignatureTrustEngine(trustEngine);
		signatureProfileValidator.validate(response.getSignature());
		if (!trustEngine.validate(response.getSignature(),
				new CriteriaSet(new SignatureValidationParametersCriterion(vparam))))
			throw new IllegalArgumentException("SAML signature verification failed");
	}

	/**
	 * Validates potentially encrypted SAML assertions from a response
	 * 
	 * @param response {@link Response}
	 * @return At least one {@link SamlAssertion}
	 * @throws Exception if an assertion fails to validate
	 */
	Iterable<IuSamlAssertion> validateAssertions(Response response) throws Exception {
		final Queue<IuSamlAssertion> samlAssertions = new ArrayDeque<>();

		for (Assertion assertion : response.getAssertions())
			samlAssertions.offer(validateAssertion(assertion));

		for (EncryptedAssertion encryptedAssertion : response.getEncryptedAssertions())
			samlAssertions.offer(validateAssertion(decrypter.decrypt(encryptedAssertion)));

		final var principalNameAttribute = config.getPrincipalNameAttribute();
		String principalName = null;
		for (final var samlAssertion : samlAssertions) {
			final var assertionAuthnInstant = samlAssertion.getAuthnInstant();
			if (assertionAuthnInstant != null) {
				final var attributes = samlAssertion.getAttributes();
				final var assertionPrincipalName = Objects.requireNonNull( //
						attributes.get(principalNameAttribute), //
						principalNameAttribute);

				principalName = IuObject.once(principalName, assertionPrincipalName);
			}
		}

		Objects.requireNonNull(principalName,
				"SAML Response must have at least one assertion with an AuthnStatement and principal name attribute "
						+ principalNameAttribute);

		return samlAssertions;
	}

	/**
	 * Validates a single decrypted SAML assertion.
	 *
	 * <p>
	 * Each assertion is validated in a {@link ValidationContext} of its own, so
	 * the subject confirmation one assertion carries can't vouch for another. An
	 * assertion with an authentication statement must carry its own confirmed
	 * subject confirmation.
	 * </p>
	 *
	 * @param assertion {@link Assertion}
	 * @return validated {@link SamlAssertion}
	 * @throws AssertionValidationException from {@link SAML20AssertionValidator}
	 * @throws IllegalArgumentException     if the assertion isn't valid
	 */
	IuSamlAssertion validateAssertion(Assertion assertion) throws AssertionValidationException {
		final var validationContext = new ValidationContext(staticParameters);
		final var result = assertionValidator.validate(assertion, validationContext);
		if (!ValidationResult.VALID.equals(result))
			throw new IllegalArgumentException("SAML assertion validation result " + result + ": "
					+ validationContext.getValidationFailureMessages());

		LOG.fine(() -> "saml:valid-assertion\n" + XmlDomUtil.getContent(assertion.getDOM()));

		final var samlAssertion = new SamlAssertion(assertion);
		if (samlAssertion.getAuthnInstant() != null)
			verifySubjectConfirmation(validationContext);
		return samlAssertion;
	}

	/**
	 * Verifies that an assertion's validation provided a confirmed subject
	 * confirmation.
	 *
	 * @param validationContext {@link ValidationContext} the assertion was
	 *                          validated in
	 */
	void verifySubjectConfirmation(ValidationContext validationContext) {
		final var confirmation = (SubjectConfirmation) Objects.requireNonNull(
				validationContext.getDynamicParameters()
						.get(SAML2AssertionValidationParameters.CONFIRMED_SUBJECT_CONFIRMATION),
				"Missing subject confirmation: " + validationContext.getValidationFailureMessages() + "\n"
						+ validationContext.getDynamicParameters());

		LOG.fine(() -> "saml:subject-confirmation\n" + XmlDomUtil.getContent(confirmation.getDOM()));
	}

}
