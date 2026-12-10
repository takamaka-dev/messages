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
 * The signed content ({@code pl}) of {@code DELETE_CONVERSATION} (DR-078 R-C, DELETION_WIRE_CONTRACT v1.1 §4.3):
 * {@code {"conversation_hash_name", nonce, ts, aud?}}. Only the conversation owner (the creator, DR-068), whether or
 * not it already left ({@code NOT_CONVERSATION_OWNER} otherwise). The envelope is kept verbatim in the conversation
 * tombstone and returned as {@code refusal.envelope} with every {@code CONVERSATION_DELETED}; members verify it
 * under the creator's key from their local {@code creation_json}.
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
public class DeleteConversationSignedContentBean {

    /**
     * The signed operation = the envelope's {@code message_type} ({@code "DELETE_CONVERSATION"}). Required (contract
     * v1.3 §2.2): it is what makes an owner's leave envelope impossible to pass off as a delete. The verifier refuses a
     * missing or different value.
     */
    @JsonProperty("op")
    private String op;

    /** The conversation hash (64 hex). */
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
