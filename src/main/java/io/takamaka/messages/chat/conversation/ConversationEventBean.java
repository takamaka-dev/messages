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
 * One element of the {@code retrieveconversationevents} stream (DR-078, DELETION_WIRE_CONTRACT v1.1 §4.4):
 * {@code {"event_type", "conversation_hash_name", "member", "server_time", "signed_envelope"}}.
 *
 * <p>{@code event_type} is one of {@code ChatRefusalCodes.EventType}: {@code MEMBER_LEFT} (the envelope is the
 * member's {@code LEAVE_CONVERSATION}), {@code MEMBER_DEREGISTERED} (the account-wide {@code DEREGISTER_USER}, no hash
 * inside) or {@code MEMBER_REACTIVATED} (the member's {@code REACTIVATE_USER}).</p>
 *
 * <p><b>Client rule (R-B):</b> verify {@code signed_envelope} under {@code member} ({@code from == member}); for
 * {@code MEMBER_LEFT} also {@code pl.conversation_hash_name ==} this conversation; only then apply it. Unsigned server
 * data around a verbatim signed envelope. {@code NON_NULL}, {@code ignoreUnknown}.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ConversationEventBean {

    /** {@code MEMBER_LEFT} · {@code MEMBER_DEREGISTERED} · {@code MEMBER_REACTIVATED}. */
    @JsonProperty("event_type")
    private String eventType;

    /** The conversation hash (64 hex). */
    @JsonProperty("conversation_hash_name")
    private String conversationHashName;

    /** The member the event is about (its identity public key). */
    @JsonProperty("member")
    private String member;

    /** The server time of the event, ms since the epoch: the {@code since} cursor of the next call. */
    @JsonProperty("server_time")
    private Long serverTime;

    /** The member's signed envelope, verbatim JSON. */
    @JsonProperty("signed_envelope")
    private String signedEnvelope;
}
