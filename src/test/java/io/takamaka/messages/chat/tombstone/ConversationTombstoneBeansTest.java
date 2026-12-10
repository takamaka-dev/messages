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
import io.takamaka.messages.chat.conversation.ConversationEventBean;
import io.takamaka.messages.chat.conversation.DeleteConversationRequestBean;
import io.takamaka.messages.chat.conversation.LeaveConversationRequestBean;
import io.takamaka.messages.chat.conversation.RetrieveConversationEventsRequestBean;
import io.takamaka.messages.chat.core.NonceResponseBean;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * DR-078 conversation requests (DELETION_WIRE_CONTRACT v1.1 §4): leave, owner delete, events catch-up.
 */
class ConversationTombstoneBeansTest {

    static final ObjectMapper M = new ObjectMapper();
    static final String CONV = "a1b2c3d4e5f6789012345678901234567890123456789012345678901234abcd";
    static final NonceResponseBean NONCE = new NonceResponseBean("11111111-2222-3333-4444-555555555555",
            1_765_360_000_000L, 60_000L);
    static final long TS = 1_765_360_000_500L;
    static InstanceWalletKeystoreInterface iwk;

    @BeforeAll
    static void wallet() throws Exception {
        iwk = new InstanceWalletKeyStoreBCED25519("tombstone_conversation_test_wallet", "superSecretPassword");
    }

    private static String wire(Object o) throws Exception {
        return TkmTextUtils.getJacksonMapper().writeValueAsString(o);
    }

    @Test
    void leave_canonicalForm_andVerify() throws Exception {
        LeaveConversationRequestBean req = ChatCryptoUtils.getSignedLeaveConversationRequest(CONV, NONCE, TS,
                "rschat:test", iwk, 0);
        assertEquals(CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION.name(), req.getMessageType());
        assertEquals("{\"aud\":\"rschat:test\",\"conversation_hash_name\":\"" + CONV + "\",\"nonce\":{\"liveness\":"
                + "60000,\"nonce\":\"11111111-2222-3333-4444-555555555555\",\"timestamp\":1765360000000},"
                + "\"ts\":1765360000500}", SimpleRequestHelper.getCanonicalJson(req.getPl()));
        assertInstanceOf(LeaveConversationRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(req)));
    }

    /**
     * OPEN FINDING (reported to the contract owner, 2026-12-10): {@code message_type} is outside the signature
     * (DR-025 convention) and the v1.1 {@code pl} of a leave and of an owner delete have the SAME shape, so the
     * same {@code pl} bytes carry the same signature under both types. An owner's {@code MEMBER_LEFT} envelope
     * (handed to every member by {@code retrieveconversationevents}) re-typed as {@code DELETE_CONVERSATION} verifies
     * under the owner's key: a server could show a forged «deleted by the owner». (Re-submission to the server is
     * stopped by the consumed nonce; the client-side verification is not.) This test pins the current v1.1 behaviour;
     * it must flip when the contract adds a signed discriminator to {@code pl}.
     */
    @Test
    void leaveAndDelete_shareTheSignature_typeIsNotSigned_v11Finding() throws Exception {
        LeaveConversationRequestBean leave = ChatCryptoUtils.getSignedLeaveConversationRequest(CONV, NONCE, TS, null,
                iwk, 0);
        DeleteConversationRequestBean del = ChatCryptoUtils.getSignedDeleteConversationRequest(CONV, NONCE, TS, null,
                iwk, 0);
        assertInstanceOf(DeleteConversationRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(del)));
        assertEquals(leave.getSignature(), del.getSignature());
        // the re-typed leave verifies as a delete
        ObjectNode retyped = M.readValue(wire(leave), ObjectNode.class);
        retyped.put("message_type", CHAT_MESSAGE_TYPES.DELETE_CONVERSATION.name());
        assertInstanceOf(DeleteConversationRequestBean.class,
                ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(retyped)));
        // the envelope hash (whole envelope) still tells them apart
        assertNotEquals(ChatCryptoUtils.envelopeHash(leave), ChatCryptoUtils.envelopeHash(del));
    }

    @Test
    void events_sinceZeroIsEmitted_andTamperFails() throws Exception {
        RetrieveConversationEventsRequestBean req = ChatCryptoUtils.getSignedRetrieveConversationEventsRequest(CONV,
                0L, TS, null, iwk, 0);
        assertEquals("{\"conversation_hash_name\":\"" + CONV + "\",\"since\":0,\"ts\":1765360000500}",
                SimpleRequestHelper.getCanonicalJson(req.getPl()));
        ObjectNode tree = M.readValue(wire(req), ObjectNode.class);
        ((ObjectNode) tree.get("pl")).put("since", 1);
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(tree)));
    }

    @Test
    void conversationEvent_wireKeys() throws Exception {
        ConversationEventBean e = new ConversationEventBean("MEMBER_LEFT", CONV, "m.", 7L, "{}");
        assertEquals("{\"event_type\":\"MEMBER_LEFT\",\"conversation_hash_name\":\"" + CONV + "\",\"member\":\"m.\","
                + "\"server_time\":7,\"signed_envelope\":\"{}\"}", M.writeValueAsString(e));
        assertEquals(e, M.readValue("{\"event_type\":\"MEMBER_LEFT\",\"conversation_hash_name\":\"" + CONV
                + "\",\"member\":\"m.\",\"server_time\":7,\"signed_envelope\":\"{}\",\"later\":true}",
                ConversationEventBean.class));
    }
}
