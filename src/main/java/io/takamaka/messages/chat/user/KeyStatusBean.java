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
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One element of the {@code requestkeystatus} stream (DR-078, DELETION_WIRE_CONTRACT v1.1 §3.3): the account state
 * of one requested address, in request order. Unsigned server data; the envelopes it carries are verbatim signed
 * JSON strings the client verifies itself.
 *
 * <table>
 * <caption>Members</caption>
 * <tr><th>Key</th><th>When</th></tr>
 * <tr><td>{@code address}</td><td>always</td></tr>
 * <tr><td>{@code state}</td><td>always: {@code REGISTERED} · {@code DEREGISTERED} · {@code INACTIVE} (later) ·
 * {@code UNKNOWN} (no row) — {@code ChatRefusalCodes.KeyStatus}</td></tr>
 * <tr><td>{@code since}</td><td>not {@code UNKNOWN}: the server {@code state_time}</td></tr>
 * <tr><td>{@code registration}</td><td>{@code REGISTERED}: the stored registration envelope, verbatim</td></tr>
 * <tr><td>{@code deregistration}</td><td>{@code DEREGISTERED}, or {@code REGISTERED} after a reactivation</td></tr>
 * <tr><td>{@code deregistration_hash}</td><td>with {@code deregistration}: server-computed; the client
 * recomputes it ({@code ChatCryptoUtils.envelopeHash})</td></tr>
 * <tr><td>{@code reactivation}</td><td>after a reactivation: the reactivation envelope, verbatim</td></tr>
 * </table>
 *
 * <p>Since contract v1.4 a reactivation carries its registration (one call), so the server moves straight to
 * {@code REGISTERED}. Should a server still hold a reactivated-but-unregistered row, it reports it as
 * {@code DEREGISTERED} with {@code reactivation}, so no client shows a key that is not there yet. Every envelope here
 * is checked with {@code ChatCryptoUtils.verifyForSlot} ({@code KEY_STATUS_*} slots). {@code NON_NULL},
 * {@code ignoreUnknown}.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class KeyStatusBean {

    /** The requested identity. */
    @JsonProperty("address")
    private String address;

    /** {@code REGISTERED} · {@code DEREGISTERED} · {@code INACTIVE} · {@code UNKNOWN}. */
    @JsonProperty("state")
    private String state;

    /** The server time of the current state, ms since the epoch; absent for {@code UNKNOWN}. */
    @JsonProperty("since")
    private Long since;

    /** The stored registration envelope, verbatim JSON (what {@code requestkeys} returns). */
    @JsonProperty("registration")
    private String registration;

    /** The deregistration envelope, verbatim JSON. */
    @JsonProperty("deregistration")
    private String deregistration;

    /** The envelope hash of {@link #deregistration} (SHA3-256 of its JCS form, lowercase hex). */
    @JsonProperty("deregistration_hash")
    private String deregistrationHash;

    /** The reactivation envelope, verbatim JSON. */
    @JsonProperty("reactivation")
    private String reactivation;
}
