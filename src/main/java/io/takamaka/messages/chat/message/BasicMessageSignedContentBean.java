/*
 * Copyright 2024 AiliA SA.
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
package io.takamaka.messages.chat.message;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.takamaka.extra.beans.EncMessageBean;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class BasicMessageSignedContentBean {

    @JsonProperty("conversation_hash_name")
    private String conversationHashName;
    /**
     * optional field to send a "cite user notification" to the conversation
     * members listed
     */
    @JsonProperty("cited_users")
    private List<String> citedUsers;

    @JsonProperty("encrypted_content")
    private EncMessageBean encryptedContent;

    /**
     * Optional signed freshness timestamp, ms since the epoch, the signing moment (DR-078 R-E, contract §7).
     *
     * <p><b>Stage 1: understood, emitted by nobody.</b> A verifier that does not know this field drops it and
     * then fails the signature, so senders emit it only once {@code serverinfo.signedTimestamps} is {@code true}
     * (P-11). The server checks it against its window when present and accepts its absence.</p>
     *
     * <p>{@code NON_NULL} on THIS field only: a {@code null} ts is absent from the wire and from the canonical
     * form, so every legacy envelope re-canonicalises byte-identically. Do NOT move this to class level:
     * {@code cited_users: null} is part of the signed legacy canonical form and must stay emitted.</p>
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("ts")
    private Long ts;

    /**
     * The legacy (pre-1.17) three-field constructor, kept explicitly: downstream callers compile unchanged and
     * build a content without {@code ts}.
     *
     * @param conversationHashName the conversation hash
     * @param citedUsers the cited users (may be null: emitted as {@code null})
     * @param encryptedContent the encrypted content
     */
    public BasicMessageSignedContentBean(String conversationHashName, List<String> citedUsers,
            EncMessageBean encryptedContent) {
        this(conversationHashName, citedUsers, encryptedContent, null);
    }
}
