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
package io.takamaka.messages.chat.voip;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The answer of {@code registervoiptoken} / {@code unregistervoiptoken} (DR-074 §5.4): the shape of
 * {@code FcmTokenRegistrationResponseBean}. Never an error signal on the stream; always a bean. The codes are in
 * {@link VoipTokenRules}.
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class VoipTokenResponseBean {

    private boolean success;
    private String message;
    /** Null on success. */
    @JsonProperty("error_code")
    private String errorCode;
    /** The server clock at the accepted call, epoch ms. Null on an error. */
    @JsonProperty("registration_time")
    private Long registrationTime;

    /**
     * DR-074 amendment 2 §3.1: the key id of the push key the server STORED for this registration, lower hex of
     * {@code PushSeal.kid} (16 characters, {@link VoipTokenRules#pushKeyId}), computed by the server itself. Echoed only
     * when stored; OMITTED otherwise ({@code NON_NULL} on this field only), so every existing answer serialises
     * byte-identically. The echo is the device's proof that its VoIP ring will be sealed («acked», §4.4).
     */
    @JsonProperty("push_key_id")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String pushKeyId;

    /** The answer without {@code push_key_id} (the form before DR-074 amendment 2); existing callers compile unchanged. */
    public VoipTokenResponseBean(boolean success, String message, String errorCode, Long registrationTime) {
        this(success, message, errorCode, registrationTime, null);
    }

    /**
     * True when the refusal is {@code RATE_LIMIT_EXCEEDED}: the request was not judged and its nonce was not spent.
     * Retry later with a fresh nonce; never treat it as a final failure. Not a wire member.
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isRetryLater() {
        return !success && VoipTokenRules.isRetryLater(errorCode);
    }

    public static VoipTokenResponseBean success(String message, Long registrationTime) {
        return new VoipTokenResponseBean(true, message, null, registrationTime);
    }

    /** A success that echoes the stored key's id (DR-074 amendment 2 §3.1); {@code pushKeyId} null = nothing stored. */
    public static VoipTokenResponseBean success(String message, Long registrationTime, String pushKeyId) {
        return new VoipTokenResponseBean(true, message, null, registrationTime, pushKeyId);
    }

    public static VoipTokenResponseBean error(String errorCode, String message) {
        return new VoipTokenResponseBean(false, message, errorCode, null);
    }
}
