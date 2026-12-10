/*
 * Copyright 2026 AiliA SA.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.takamaka.messages.chat.user;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.takamaka.messages.chat.core.NonceResponseBean;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The signed content ({@code pl}) of {@code REACTIVATE_USER} (DR-078 R-A, DELETION_WIRE_CONTRACT v1.1 §3.2):
 * {@code {op, nonce, ts, aud?, "reactivate": true, "reactivates": <deregistration_hash>, "registration": {…}}}
 * (contract v1.4: the registration travels inside the signed reactivation, one call).
 *
 * <p>{@code reactivates} names the LATEST deregistration envelope (its {@code ChatCryptoUtils.envelopeHash}, 64
 * lowercase hex). A contact that stored that tombstone hash accepts the address as registered again only if this
 * envelope verifies under the address, its {@code reactivates} equals the stored hash and its {@code ts} is after the
 * deregistration's {@code ts}. Server refusals: {@code NOT_DEREGISTERED}, {@code REACTIVATION_MISMATCH} (with the
 * current hash in the refusal), {@code VALIDATION_ERROR} when {@code reactivate} is not {@code true}.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
// STRICT (contract v1.4, Iris §7.299 M-1): an unknown key, signed or not, top level or in pl, fails the parse and so
// the verification; the envelope hash then never depends on how a tolerant parser dropped keys.
@JsonIgnoreProperties(ignoreUnknown = false)
public class ReactivateUserSignedContentBean {

    /**
     * The signed operation = the envelope's {@code message_type} ({@code "REACTIVATE_USER"}). Required (contract v1.3
     * §2.2); the verifier refuses a missing or different value.
     */
    @JsonProperty("op")
    private String op;

    /** The server nonce, consumed atomically. Required. */
    @JsonProperty("nonce")
    private NonceResponseBean nonce;

    /** The signing moment, ms since the epoch. Required. */
    @JsonProperty("ts")
    private Long ts;

    /** Optional: {@code serverinfo.audience}. */
    @JsonProperty("aud")
    private String aud;

    /** The explicit consent: must be {@code true}. */
    @JsonProperty("reactivate")
    private Boolean reactivate;

    /** The envelope hash of the latest deregistration of this identity (the tombstone id). */
    @JsonProperty("reactivates")
    private String reactivates;

    /**
     * Contract v1.4 (Q-5, one-call reactivation): the complete {@code REGISTER_USER_SIGNED_REQUEST} envelope of the
     * identity, signed by it over its own content as an ordinary registration. Required. It sits INSIDE {@code pl}, so
     * the reactivation signature covers it too. The verifier requires: same {@code from} as the reactivation, type
     * {@code REGISTER_USER_SIGNED_REQUEST}, a valid signature of its own, and the same {@code nonce.nonce} as this
     * {@code pl}. The server stores it as the identity's registration on success (no separate {@code registeruser}).
     */
    @JsonProperty("registration")
    private RegisterUserRequestBean registration;
}
