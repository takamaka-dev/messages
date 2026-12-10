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
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The signed content ({@code pl}) of {@code RETRIEVE_CONVERSATION_EVENTS} (DR-078, DELETION_WIRE_CONTRACT v1.1
 * §4.4): {@code {"conversation_hash_name", "since", ts, aud?}}. A read: no nonce. Readers: active members. The answer
 * is a stream of {@link ConversationEventBean} ordered {@code server_time, event_id}, the page completed to its last
 * millisecond (as {@code retrievedeletions}).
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
public class RetrieveConversationEventsSignedContentBean {

    /**
     * The signed operation = the envelope's {@code message_type} ({@code "RETRIEVE_CONVERSATION_EVENTS"}). Required
     * (contract v1.3 §2.2); the verifier refuses a missing or different value.
     */
    @JsonProperty("op")
    private String op;

    /** The conversation hash (64 hex). */
    @JsonProperty("conversation_hash_name")
    private String conversationHashName;

    /** The server-time cursor, exclusive; {@code 0} = all (emitted: {@code NON_NULL} keeps a zero). */
    @JsonProperty("since")
    private Long since;

    /** The signing moment, ms since the epoch. Required. */
    @JsonProperty("ts")
    private Long ts;

    /** Optional: {@code serverinfo.audience}. */
    @JsonProperty("aud")
    private String aud;
}
