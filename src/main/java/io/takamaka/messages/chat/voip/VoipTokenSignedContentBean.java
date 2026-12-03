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

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.takamaka.messages.chat.core.NonceResponseBean;
import java.util.Set;
import java.util.TreeSet;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The signed content of {@code registervoiptoken} / {@code unregistervoiptoken} (DR-074 §5.2): the PushKit token of
 * one iOS install, registered by one identity.
 *
 * <p><b>Nine members: seven required, two optional.</b> The seven of DR-074 §5.2 ({@code nonce}, {@code op},
 * {@code aud}, {@code vt}, {@code env}, {@code tp}, {@code did}) are required and non-null. The server fills in nothing
 * and normalises nothing: a member that is absent, {@code null} or outside its pattern is refused
 * ({@link VoipTokenRules#check}). The JSON keys are the Java field names, except the two optional members
 * {@code push_key} / {@code push_seal}. No float, no double (JCS number rule). No {@code @JsonPropertyOrder}: the
 * order is the canonicaliser's.</p>
 *
 * <p><b>The sealed-ring pair (DR-074 amendment 2 §3.1).</b> {@code push_key} and {@code push_seal} come BOTH or
 * NEITHER, and only on {@code op = register}; they are OMITTED when null ({@code NON_NULL} on those two fields only,
 * never on the class: the seven keep their explicit {@code null} in the signed bytes, which is what makes a
 * {@code "did":null} content verify and then fail the field check). So a seven-member content serialises
 * byte-identically to the content signed before the amendment. A client sends the pair only to a server whose
 * {@code serverinfo.voipPushSealSuites} lists the suite: an older server drops the two unknown keys, re-derives the
 * canonical form without them and refuses the signature ({@code SIGNATURE_ERROR}).</p>
 *
 * <p><b>No key outside the nine.</b> A key this bean does not know is collected by {@link #putUnknownKey} and never
 * written back, so (a) if the client signed it, the re-derived canonical form lacks it and the signature fails, and
 * (b) if it was added unsigned, the signature verifies and {@link VoipTokenRules#check} refuses the content. Either
 * way the content is refused, whatever the decoder's own unknown-property setting.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@NoArgsConstructor
public class VoipTokenSignedContentBean {

    /** The {@code NonceResponseBean} of the {@code nonce} route. Single use, consumed before the action. */
    private NonceResponseBean nonce;
    /** {@code register} or {@code unregister}: binds the operation inside the signature. */
    private String op;
    /** The server audience {@code rschat:<net>}, from {@code serverinfo.audience}. */
    private String aud;
    /** The PushKit token: lowercase hex, even length, 64 to 200 characters. Never normalised by the server. */
    private String vt;
    /** The APNs environment of the BUILD: {@code sandbox} or {@code production}. */
    private String env;
    /** The app's bundle id, without the {@code .voip} suffix. */
    private String tp;
    /** The per-install id the client also sends as FCM {@code device_id}. Used for the pairing only. */
    private String did;

    /**
     * DR-074 amendment 2 §3.1: the install's X25519 push public key for the sealed VoIP ring
     * ({@code io.takamaka.messages.call.PushSeal}), Base64URL with {@code .} padding, 32 bytes = 44 characters, the
     * encoding of {@code FcmTokenRegistrationSignedContentBean.push_key}. Sent together with {@link #pushSeal} or not
     * at all, on {@code register} only. Checked by {@code PushSeal.validatePushKey} ({@code INVALID_PUSH_KEY}).
     * OMITTED when null ({@code NON_NULL} on this field only). Never logged, so it is left out of the Lombok
     * {@code toString}; serialisation and the signed bytes are untouched.
     */
    @JsonProperty("push_key")
    @JsonInclude(JsonInclude.Include.NON_NULL)   // on THIS FIELD ONLY, never on the class (see the class doc)
    @lombok.ToString.Exclude
    private String pushKey;

    /**
     * DR-074 amendment 2 §3.1: the suite of {@link #pushKey}, the ASCII id {@code tkm-push/v1}
     * ({@code PushSeal.SUITE}), matched exactly. OMITTED when null ({@code NON_NULL} on this field only).
     */
    @JsonProperty("push_seal")
    @JsonInclude(JsonInclude.Include.NON_NULL)   // on THIS FIELD ONLY, never on the class (see the class doc)
    private String pushSeal;

    /** Keys of the wire object that are not one of the nine. Never serialised. */
    @JsonIgnore
    private Set<String> unknownKeys;

    /**
     * The seven-member content (no push key): its canonical form is byte-identical to the content signed before
     * DR-074 amendment 2.
     */
    public VoipTokenSignedContentBean(NonceResponseBean nonce, String op, String aud, String vt, String env, String tp,
            String did) {
        this(nonce, op, aud, vt, env, tp, did, null, null);
    }

    /** The nine-member content (DR-074 amendment 2): {@code pushKey} and {@code pushSeal} both set, or both null. */
    public VoipTokenSignedContentBean(NonceResponseBean nonce, String op, String aud, String vt, String env, String tp,
            String did, String pushKey, String pushSeal) {
        this.nonce = nonce;
        this.op = op;
        this.aud = aud;
        this.vt = vt;
        this.env = env;
        this.tp = tp;
        this.did = did;
        this.pushKey = pushKey;
        this.pushSeal = pushSeal;
    }

    @JsonAnySetter
    public void putUnknownKey(String key, Object value) {
        if (unknownKeys == null) {
            unknownKeys = new TreeSet<>();
        }
        unknownKeys.add(key);
    }

    /** True when the wire object carried a key outside the nine. */
    public boolean hasUnknownKeys() {
        return unknownKeys != null && !unknownKeys.isEmpty();
    }
}
