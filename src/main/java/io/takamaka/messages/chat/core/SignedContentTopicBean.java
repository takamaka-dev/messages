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
package io.takamaka.messages.chat.core;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.takamaka.extra.beans.EncMessageBean;
import io.takamaka.messages.chat.conversation.TopicKeyDistributionMapBean;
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
public class SignedContentTopicBean {

    /**
     * sha3-256(topic title) b64url
     */
    @JsonProperty("topic_title_hash")
    private String topicTitleHash;
    /**
     * sha3-256(symmetricKey) b64url
     */
    @JsonProperty("topic_symmetric_key_signature")
    private String topicSymmetricKeySignature;
    /**
     * password encrypted TopicTitleKeyBean
     */
    @JsonProperty("topic_description")
    private EncMessageBean topicDescription;
    /**
     * list of members with encrypted symmetricTopicKey
     */
    @JsonProperty("topic_members_map")
    private TopicKeyDistributionMapBean topicMembersMap;

    /**
     * Optional signed freshness timestamp of the creation, ms since the epoch (DR-078 R-E, contract §7). Stage 1:
     * understood (window-checked when present), emitted by nobody. {@code NON_NULL} on this field only, so a
     * creation without it canonicalises byte-identically to 1.16.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("ts")
    private Long ts;

    /**
     * The legacy (pre-1.17) four-field constructor, kept explicitly so downstream callers compile unchanged.
     *
     * @param topicTitleHash the topic title hash
     * @param topicSymmetricKeySignature the topic symmetric key signature
     * @param topicDescription the encrypted topic description
     * @param topicMembersMap the members with their encrypted symmetric key
     */
    public SignedContentTopicBean(String topicTitleHash, String topicSymmetricKeySignature,
            EncMessageBean topicDescription, TopicKeyDistributionMapBean topicMembersMap) {
        this(topicTitleHash, topicSymmetricKeySignature, topicDescription, topicMembersMap, null);
    }
}
