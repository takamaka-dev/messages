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
package io.takamaka.messages.chat.conversation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.takamaka.messages.chat.core.NonceResponseBean;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The signed content ({@code pl}) of {@code LEAVE_CONVERSATION} (DR-078 R-B, DELETION_WIRE_CONTRACT v1.1 §4.1):
 * {@code {"conversation_hash_name", nonce, ts, aud?}}. Any active member, the owner included, may leave; the
 * leaver's own rows of the conversation are purged and a membership tombstone is kept. Irreversible (no rejoin).
 * The envelope is the {@code signed_envelope} of the {@code MEMBER_LEFT} event peers verify.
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
public class LeaveConversationSignedContentBean {

    /**
     * The signed operation = the envelope's {@code message_type} ({@code "LEAVE_CONVERSATION"}). Required (contract
     * v1.3 §2.2): without it a leave {@code pl} has the same shape as an owner delete, and since {@code message_type}
     * is unsigned an owner's leave could be relabelled as a delete. The verifier refuses a missing or different value.
     */
    @JsonProperty("op")
    private String op;

    /** The conversation hash (64 hex). Peers check it equals their conversation before applying the event. */
    @JsonProperty("conversation_hash_name")
    private String conversationHashName;

    /** The server nonce, consumed atomically. Required. */
    @JsonProperty("nonce")
    private NonceResponseBean nonce;

    /** The signing moment, ms since the epoch. Required. */
    @JsonProperty("ts")
    private Long ts;

    /** Optional: {@code serverinfo.audience}. */
    @JsonProperty("aud")
    private String aud;
}
