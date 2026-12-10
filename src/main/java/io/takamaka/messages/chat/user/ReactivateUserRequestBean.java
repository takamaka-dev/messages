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
import com.fasterxml.jackson.annotation.JsonProperty;
import io.takamaka.messages.chat.core.SignedMessageBean;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * Envelope of {@code REACTIVATE_USER} on route {@code reactivateuser} (DR-078 R-A, contract §3.2). The signature
 * covers {@code JCS(pl)} only. Stored verbatim ({@code reactivation_json}) and handed to contacts by
 * {@code requestkeystatus}; since contract v1.4 it carries the registration inside its signed {@code pl} (one call).
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
// STRICT (contract v1.4, Iris §7.299 M-1): an unknown key, signed or not, top level or in pl, fails the parse and so
// the verification; the envelope hash then never depends on how a tolerant parser dropped keys.
@JsonIgnoreProperties(ignoreUnknown = false)
public class ReactivateUserRequestBean extends SignedMessageBean {

    /**
     * Full-args constructor including the inherited envelope fields.
     *
     * @param pl the signed content (sign unit)
     * @param from the identity public key (= verify key)
     * @param signature Ed25519 over {@code canonical(pl)}
     * @param messageType {@code "REACTIVATE_USER"}
     * @param signatureType {@code "Ed25519BC"}
     */
    public ReactivateUserRequestBean(
            ReactivateUserSignedContentBean pl,
            String from,
            String signature,
            String messageType,
            String signatureType) {
        super(from, signature, messageType, signatureType);
        this.pl = pl;
    }

    /** The signed content (sign unit). */
    @JsonProperty("pl")
    private ReactivateUserSignedContentBean pl;
}
