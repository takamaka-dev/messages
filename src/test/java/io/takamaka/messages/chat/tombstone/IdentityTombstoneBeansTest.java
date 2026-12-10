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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.takamaka.messages.chat.core.NonceResponseBean;
import io.takamaka.messages.chat.core.SignedMessageBean;
import io.takamaka.messages.chat.user.DeregisterUserRequestBean;
import io.takamaka.messages.chat.user.KeyStatusBean;
import io.takamaka.messages.chat.user.ReactivateUserRequestBean;
import io.takamaka.messages.chat.user.RequestKeyStatusRequestBean;
import io.takamaka.messages.exception.InvalidChatMessageSignatureException;
import io.takamaka.messages.utils.CHAT_MESSAGE_TYPES;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.SimpleRequestHelper;
import io.takamaka.wallet.InstanceWalletKeyStoreBCED25519;
import io.takamaka.wallet.InstanceWalletKeystoreInterface;
import io.takamaka.wallet.utils.TkmSignUtils;
import io.takamaka.wallet.utils.TkmTextUtils;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DR-078 identity requests (DELETION_WIRE_CONTRACT v1.1 §3): the builders sign JCS(pl) only, the verifier has a
 * case per type, the wire keys are the contract's, null members are absent, and tampering or an unknown member in
 * {@code pl} fails the signature (fail-closed).
 */
class IdentityTombstoneBeansTest {

    static final ObjectMapper M = new ObjectMapper();
    static InstanceWalletKeystoreInterface iwk;
    static final NonceResponseBean NONCE = new NonceResponseBean("11111111-2222-3333-4444-555555555555",
            1_765_360_000_000L, 60_000L);
    static final long TS = 1_765_360_000_500L;

    @BeforeAll
    static void wallet() throws Exception {
        iwk = new InstanceWalletKeyStoreBCED25519("tombstone_identity_test_wallet", "superSecretPassword");
    }

    private static String wire(Object o) throws Exception {
        return TkmTextUtils.getJacksonMapper().writeValueAsString(o);
    }

    @Test
    void deregister_signsPlOnly_andVerifies() throws Exception {
        DeregisterUserRequestBean req = ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null, iwk, 0);
        assertEquals(CHAT_MESSAGE_TYPES.DEREGISTER_USER.name(), req.getMessageType());
        String canonical = SimpleRequestHelper.getCanonicalJson(req.getPl());
        assertEquals("{\"nonce\":{\"liveness\":60000,\"nonce\":\"11111111-2222-3333-4444-555555555555\","
                + "\"timestamp\":1765360000000},\"op\":\"DEREGISTER_USER\",\"ts\":1765360000500}", canonical, "aud null => absent");
        SignedMessageBean back = ChatCryptoUtils.verifySignedMessage(wire(req));
        assertInstanceOf(DeregisterUserRequestBean.class, back);
        assertEquals(req, back);
    }

    @Test
    void deregister_withAud_isSignedToo() throws Exception {
        DeregisterUserRequestBean req = ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, "rschat:test", iwk,
                0);
        assertTrue(SimpleRequestHelper.getCanonicalJson(req.getPl()).contains("\"aud\":\"rschat:test\""));
        ObjectNode tree = M.readValue(wire(req), ObjectNode.class);
        ((ObjectNode) tree.get("pl")).put("aud", "rschat:prod");
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(tree)));
    }

    @Test
    void reactivate_namesTheDeregistrationHash() throws Exception {
        DeregisterUserRequestBean dereg = ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null, iwk, 0);
        String h = ChatCryptoUtils.envelopeHash(dereg);
        assertTrue(h.matches("^[0-9a-f]{64}$"), h);
        assertEquals(TkmSignUtils.Hash256ToHex(SimpleRequestHelper.getCanonicalJson(dereg)), h);
        // whitespace-proof: the same hash from the parsed JSON of a pretty-printed copy
        String pretty = M.writerWithDefaultPrettyPrinter().writeValueAsString(M.readTree(wire(dereg)));
        assertEquals(h, ChatCryptoUtils.envelopeHash(
                TkmTextUtils.getJacksonMapper().readValue(pretty, DeregisterUserRequestBean.class)));

        ReactivateUserRequestBean react = ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS + 1, null, h, "ZW5jX2tleQ..", "RSA4096ENC", iwk,
                0);
        assertEquals(Boolean.TRUE, react.getPl().getReactivate());
        assertEquals(h, react.getPl().getReactivates());
        JsonNode pl = M.readTree(wire(react)).get("pl");
        assertTrue(pl.get("reactivate").asBoolean());
        assertEquals(h, pl.get("reactivates").asText());
        assertInstanceOf(ReactivateUserRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(react)));
    }

    @Test
    void requestKeyStatus_hasNoNonce_andVerifies() throws Exception {
        RequestKeyStatusRequestBean req = ChatCryptoUtils.getSignedRequestKeyStatusRequest(
                List.of("a.", "b."), TS, null, iwk, 0);
        assertEquals("{\"addresses\":[\"a.\",\"b.\"],\"op\":\"REQUEST_KEY_STATUS\",\"ts\":1765360000500}",
                SimpleRequestHelper.getCanonicalJson(req.getPl()));
        assertInstanceOf(RequestKeyStatusRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(req)));
    }

    /**
     * A member this verifier does not know, SIGNED by the sender, is dropped by the parse and then fails the
     * signature (fail-closed, contract §2.2). An unsigned member appended in transit is simply dropped: the
     * verified bean is the signed one.
     */
    @Test
    void unknownMemberInPl_signed_failsTheSignature_unsigned_isDropped() throws Exception {
        DeregisterUserRequestBean req = ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null, iwk, 0);
        ObjectNode tree = M.readValue(wire(req), ObjectNode.class);
        ObjectNode pl = (ObjectNode) tree.get("pl");
        pl.put("extra", "x");
        String signedWithExtra = SimpleRequestHelper.signChatMessage(
                new org.erdtman.jcs.JsonCanonicalizer(M.writeValueAsString(pl)).getEncodedString(), iwk, 0);
        ObjectNode signed = tree.deepCopy();
        signed.put("signature", signedWithExtra);
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(signed)));

        SignedMessageBean back = ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(tree));
        assertEquals(req.getPl(), ((DeregisterUserRequestBean) back).getPl());
    }

    @Test
    void missingPl_isRefused() throws Exception {
        DeregisterUserRequestBean req = ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null, iwk, 0);
        ObjectNode tree = M.readValue(wire(req), ObjectNode.class);
        tree.remove("pl");
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(tree)));
    }

    @Test
    void keyStatus_unknown_carriesOnlyAddressAndState() throws Exception {
        KeyStatusBean k = new KeyStatusBean("a.", "UNKNOWN", null, null, null, null, null);
        assertEquals("{\"address\":\"a.\",\"state\":\"UNKNOWN\"}", M.writeValueAsString(k));
        KeyStatusBean back = M.readValue("{\"address\":\"a.\",\"state\":\"DEREGISTERED\",\"since\":5,"
                + "\"deregistration\":\"{}\",\"deregistration_hash\":\"00\",\"future\":1}", KeyStatusBean.class);
        assertEquals(5L, back.getSince());
        assertEquals("00", back.getDeregistrationHash());
        assertFalse(M.writeValueAsString(back).contains("registration\":null"));
    }
}
