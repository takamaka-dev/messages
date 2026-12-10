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
package io.takamaka.messages.chat.tombstone;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.takamaka.messages.chat.core.NonceResponseBean;
import io.takamaka.messages.chat.user.ReactivateUserRequestBean;
import io.takamaka.messages.chat.user.ReactivateUserSignedContentBean;
import io.takamaka.messages.chat.user.RegisterUserRequestBean;
import io.takamaka.messages.exception.InvalidChatMessageSignatureException;
import io.takamaka.messages.utils.CHAT_MESSAGE_TYPES;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.SimpleRequestHelper;
import io.takamaka.wallet.InstanceWalletKeyStoreBCED25519;
import io.takamaka.wallet.InstanceWalletKeystoreInterface;
import io.takamaka.wallet.utils.TkmTextUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract v1.4 (Q-5): the one-call reactivation carries the identity's own registration inside the signed {@code pl};
 * the verifier requires it present, same signer, of type REGISTER_USER_SIGNED_REQUEST, valid on its own, same nonce.
 */
class ReactivationRegistrationTest {

    static final ObjectMapper M = new ObjectMapper();
    static final NonceResponseBean NONCE = new NonceResponseBean("11111111-2222-3333-4444-555555555555",
            1_765_360_000_000L, 60_000L);
    static final NonceResponseBean OTHER_NONCE = new NonceResponseBean("99999999-2222-3333-4444-555555555555",
            1_765_360_000_000L, 60_000L);
    static final long TS = 1_765_360_100_000L;
    static final String H = "ab".repeat(32);
    static final String ENC = "ZW5jX2tleQ..";
    static final String ENC_TYPE = "RSA4096ENC";
    static InstanceWalletKeystoreInterface iwk;
    static InstanceWalletKeystoreInterface other;

    @BeforeAll
    static void wallets() throws Exception {
        iwk = new InstanceWalletKeyStoreBCED25519("tombstone_reactivation_test_wallet", "superSecretPassword");
        other = new InstanceWalletKeyStoreBCED25519("tombstone_reactivation_other_wallet", "superSecretPassword");
    }

    private static String wire(Object o) throws Exception {
        return TkmTextUtils.getJacksonMapper().writeValueAsString(o);
    }

    /** A reactivation genuinely signed by {@code iwk} over the given registration (the outer signature is valid). */
    private static String signedWith(RegisterUserRequestBean registration) throws Exception {
        return wire(ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS, null, H, registration, iwk, 0));
    }

    @Test
    void builder_carriesItsOwnRegistration_andVerifies() throws Exception {
        ReactivateUserRequestBean r = ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS, null, H, ENC, ENC_TYPE,
                iwk, 0);
        RegisterUserRequestBean reg = r.getPl().getRegistration();
        assertEquals(r.getFrom(), reg.getFrom());
        assertEquals(CHAT_MESSAGE_TYPES.REGISTER_USER_SIGNED_REQUEST.name(), reg.getMessageType());
        assertEquals(NONCE, reg.getRegisterUserRequestSignedContentBean().getNonce());
        assertTrue(SimpleRequestHelper.getCanonicalJson(r.getPl()).contains("\"registration\":{"));
        assertInstanceOf(ReactivateUserRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(r)));
        // the registration also verifies on its own (it is what the server stores)
        ChatCryptoUtils.verifySignedMessage(wire(reg));
    }

    @Test
    void missingRegistration_isRefused() throws Exception {
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(signedWith(null)));
    }

    @Test
    void registrationOfAnotherIdentity_isRefused() throws Exception {
        RegisterUserRequestBean foreign = ChatCryptoUtils.getSignedRegisterUserRequest(NONCE, ENC, ENC_TYPE, other, 0);
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(signedWith(foreign)));
    }

    @Test
    void registrationOfTheWrongType_isRefused() throws Exception {
        RegisterUserRequestBean reg = ChatCryptoUtils.getSignedRegisterUserRequest(NONCE, ENC, ENC_TYPE, iwk, 0);
        reg.setMessageType(CHAT_MESSAGE_TYPES.REQUEST_USER_KEYS.name());
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(signedWith(reg)));
    }

    @Test
    void registrationWithABadOwnSignature_isRefused_evenUnderAValidOuterSignature() throws Exception {
        RegisterUserRequestBean reg = ChatCryptoUtils.getSignedRegisterUserRequest(NONCE, ENC, ENC_TYPE, iwk, 0);
        RegisterUserRequestBean otherKey = ChatCryptoUtils.getSignedRegisterUserRequest(NONCE, "b3RoZXI.", ENC_TYPE,
                iwk, 0);
        reg.setSignature(otherKey.getSignature()); // a genuine signature, of other content
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(signedWith(reg)));
    }

    @Test
    void registrationWithAnotherNonce_isRefused() throws Exception {
        RegisterUserRequestBean reg = ChatCryptoUtils.getSignedRegisterUserRequest(OTHER_NONCE, ENC, ENC_TYPE, iwk, 0);
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(signedWith(reg)));
    }

    /** The reactivation signature covers the registration: swapping it in transit fails the outer signature. */
    @Test
    void registrationSwappedInTransit_failsTheReactivationSignature() throws Exception {
        String w = wire(ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS, null, H, ENC, ENC_TYPE, iwk, 0));
        RegisterUserRequestBean swapped = ChatCryptoUtils.getSignedRegisterUserRequest(NONCE, "b3RoZXI.", ENC_TYPE,
                iwk, 0);
        ObjectNode tree = M.readValue(w, ObjectNode.class);
        ((ObjectNode) tree.get("pl")).set("registration", M.readTree(wire(swapped)));
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(tree)));
    }

    @Test
    void plWireKeys() throws Exception {
        ReactivateUserSignedContentBean pl = ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS, null, H, ENC,
                ENC_TYPE, iwk, 0).getPl();
        assertEquals(java.util.List.of("op", "nonce", "ts", "reactivate", "reactivates", "registration"),
                iterate(M.valueToTree(pl).fieldNames()));
    }

    private static java.util.List<String> iterate(java.util.Iterator<String> it) {
        java.util.List<String> l = new java.util.ArrayList<>();
        it.forEachRemaining(l::add);
        return l;
    }
}
