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
 * The signed content ({@code pl}) of {@code DEREGISTER_USER} (DR-078, DELETION_WIRE_CONTRACT v1.1 §3.1):
 * {@code {nonce, ts, aud?}}. The signer ({@code from}) deregisters its own identity on this server; the whole
 * envelope, stored verbatim, is the tombstone contacts see, and its envelope hash (§2.3) is the tombstone id a
 * reactivation must name.
 *
 * <p>{@code NON_NULL} at class level (no signed history) and STRICT ({@code ignoreUnknown = false}): an unknown key
 * fails the parse and so the verification, as every new request and {@code pl} of the contract (§2.2, v1.4).</p>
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
public class DeregisterUserSignedContentBean {

    /**
     * The signed operation = the envelope's {@code message_type} ({@code "DEREGISTER_USER"}). Required (contract v1.3
     * §2.2): {@code message_type} itself is outside the signature, so without this a signed {@code pl} could be
     * relabelled as another type of the same shape. The verifier refuses a missing or different value.
     */
    @JsonProperty("op")
    private String op;

    /** The server nonce ({@code nonce} route), consumed atomically. Required ({@code NONCE_INVALID}). */
    @JsonProperty("nonce")
    private NonceResponseBean nonce;

    /** The signing moment, ms since the epoch. Required ({@code TIMESTAMP_REQUIRED} / {@code STALE_TIMESTAMP}). */
    @JsonProperty("ts")
    private Long ts;

    /** Optional: {@code serverinfo.audience}; present and different ⇒ {@code AUD_MISMATCH}. */
    @JsonProperty("aud")
    private String aud;
}
