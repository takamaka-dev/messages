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
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The signed content ({@code pl}) of {@code REQUEST_KEY_STATUS} (DR-078, DELETION_WIRE_CONTRACT v1.1 §3.3):
 * {@code {"addresses": [...], ts, aud?}}. A read: no nonce, {@code ts} inside the server window (as
 * {@code getuseroptions}). 1..50 addresses ({@code max-user-key-request-batch}); a deregistered reader may read.
 * The answer is a stream of {@link KeyStatusBean}, one per address, in request order.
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
public class RequestKeyStatusSignedContentBean {

    /**
     * The signed operation = the envelope's {@code message_type} ({@code "REQUEST_KEY_STATUS"}). Required (contract
     * v1.3 §2.2); the verifier refuses a missing or different value.
     */
    @JsonProperty("op")
    private String op;

    /** The identities (public keys, Base64URL with {@code .} padding) whose state is asked. */
    @JsonProperty("addresses")
    private List<String> addresses;

    /** The signing moment, ms since the epoch. Required. */
    @JsonProperty("ts")
    private Long ts;

    /** Optional: {@code serverinfo.audience}. */
    @JsonProperty("aud")
    private String aud;
}
