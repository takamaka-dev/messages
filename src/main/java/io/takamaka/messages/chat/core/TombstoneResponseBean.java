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
package io.takamaka.messages.chat.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The typed answer of the four DR-078 writes — {@code deregisteruser}, {@code reactivateuser},
 * {@code leaveconversation}, {@code deleteconversation} (DELETION_WIRE_CONTRACT v1.1 §2.5).
 *
 * <table>
 * <caption>Members</caption>
 * <tr><td>{@code success}</td><td>always</td></tr>
 * <tr><td>{@code error_code}</td><td>a §6.1 code, uppercase; absent on success</td></tr>
 * <tr><td>{@code server_time}</td><td>always (clock correction)</td></tr>
 * <tr><td>{@code effective_at}</td><td>the server time of the deregistration / reactivation / leave / delete</td></tr>
 * <tr><td>{@code envelope_hash}</td><td>{@code ChatCryptoUtils.envelopeHash} of the request just accepted</td></tr>
 * <tr><td>{@code refusal}</td><td>the {@link ChatRefusal} detail on failure</td></tr>
 * <tr><td>{@code purged}</td><td>informational counts</td></tr>
 * <tr><td>{@code conversation_deleted}</td><td>leave only: this was the last active member (R-D)</td></tr>
 * </table>
 *
 * <p>{@code NON_NULL}, {@code ignoreUnknown}.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class TombstoneResponseBean {

    /** Whether the write was applied. Always emitted. */
    @JsonProperty("success")
    private boolean success;

    /** The §6.1 code on failure; absent on success. */
    @JsonProperty("error_code")
    private String errorCode;

    /** The server clock, ms since the epoch. Always set. */
    @JsonProperty("server_time")
    private Long serverTime;

    /** The server time the write took effect. */
    @JsonProperty("effective_at")
    private Long effectiveAt;

    /** The envelope hash of the accepted request (deregistration: the tombstone id contacts will see). */
    @JsonProperty("envelope_hash")
    private String envelopeHash;

    /** The refusal detail on failure. */
    @JsonProperty("refusal")
    private ChatRefusal refusal;

    /** Informational purge counts (leave, delete, deregistration). */
    @JsonProperty("purged")
    private Purged purged;

    /** Leave only: {@code true} when the leaver was the last active member and the conversation was deleted. */
    @JsonProperty("conversation_deleted")
    private Boolean conversationDeleted;

    /** The purge counts: {@code {"messages","attachments","receipts","notifications"}}. Informational. */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Purged {

        @JsonProperty("messages")
        private Long messages;

        @JsonProperty("attachments")
        private Long attachments;

        @JsonProperty("receipts")
        private Long receipts;

        @JsonProperty("notifications")
        private Long notifications;
    }

    /**
     * A success answer.
     *
     * @param serverTime the server clock
     * @param effectiveAt the time the write took effect
     * @param envelopeHash the envelope hash of the accepted request
     * @return the answer (purge counts and {@code conversation_deleted} set afterwards when relevant)
     */
    public static TombstoneResponseBean ok(long serverTime, long effectiveAt, String envelopeHash) {
        TombstoneResponseBean b = new TombstoneResponseBean();
        b.setSuccess(true);
        b.setServerTime(serverTime);
        b.setEffectiveAt(effectiveAt);
        b.setEnvelopeHash(envelopeHash);
        return b;
    }

    /**
     * A refusal answer: {@code error_code} and {@code server_time} are taken from the refusal.
     *
     * @param refusal the refusal (its code, key and server time set)
     * @return the answer
     */
    public static TombstoneResponseBean refused(ChatRefusal refusal) {
        TombstoneResponseBean b = new TombstoneResponseBean();
        b.setSuccess(false);
        b.setErrorCode(refusal.getCode());
        b.setServerTime(refusal.getServerTime());
        b.setRefusal(refusal);
        return b;
    }
}
