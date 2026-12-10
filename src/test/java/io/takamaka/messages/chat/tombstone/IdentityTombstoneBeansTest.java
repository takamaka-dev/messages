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
    static final String CONV = "a1b2c3d4e5f6789012345678901234567890123456789012345678901234abcd";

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
     * Contract v1.4 (Iris §7.299 M-1): the twelve DR-078 beans (six envelopes, six pl) are STRICT. One unknown key,
     * unsigned and added in transit, at the top level of each envelope or inside each pl, fails verification; a signed
     * unknown key in pl fails too. Twelve cases: 6 types x (envelope, pl).
     */
    @Test
    void unknownKey_inEachOfTheTwelveBeans_failsVerification() throws Exception {
        java.util.List<SignedMessageBean> all = List.of(
                ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null, iwk, 0),
                ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS, null, "ab".repeat(32), "ZW5jX2tleQ..",
                        "RSA4096ENC", iwk, 0),
                ChatCryptoUtils.getSignedRequestKeyStatusRequest(List.of("a."), TS, null, iwk, 0),
                ChatCryptoUtils.getSignedLeaveConversationRequest(CONV, NONCE, TS, null, iwk, 0),
                ChatCryptoUtils.getSignedDeleteConversationRequest(CONV, NONCE, TS, null, iwk, 0),
                ChatCryptoUtils.getSignedRetrieveConversationEventsRequest(CONV, 0L, TS, null, iwk, 0));
        int cases = 0;
        for (SignedMessageBean req : all) {
            String type = req.getMessageType();
            ChatCryptoUtils.verifySignedMessage(wire(req)); // control: the untouched envelope verifies
            ObjectNode top = M.readValue(wire(req), ObjectNode.class);
            top.put("x_extra", "1");
            assertThrows(InvalidChatMessageSignatureException.class,
                    () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(top)), type + " envelope");
            cases++;
            ObjectNode inPl = M.readValue(wire(req), ObjectNode.class);
            ((ObjectNode) inPl.get("pl")).put("x_extra", "1");
            assertThrows(InvalidChatMessageSignatureException.class,
                    () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(inPl)), type + " pl");
            cases++;
        }
        assertEquals(12, cases);

        // a SIGNED unknown key in pl fails as well
        DeregisterUserRequestBean req = ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null, iwk, 0);
        ObjectNode tree = M.readValue(wire(req), ObjectNode.class);
        ObjectNode pl = (ObjectNode) tree.get("pl");
        pl.put("extra", "x");
        tree.put("signature", SimpleRequestHelper.signChatMessage(
                new org.erdtman.jcs.JsonCanonicalizer(M.writeValueAsString(pl)).getEncodedString(), iwk, 0));
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(tree)));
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
