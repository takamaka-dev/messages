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
import io.takamaka.messages.chat.core.SignedMessageBean;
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
                + "\"op\":\"LEAVE_CONVERSATION\",\"ts\":1765360000500}", SimpleRequestHelper.getCanonicalJson(req.getPl()));
        assertInstanceOf(LeaveConversationRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(req)));
    }

    private static String relabel(SignedMessageBean envelope, CHAT_MESSAGE_TYPES type) throws Exception {
        ObjectNode tree = M.readValue(wire(envelope), ObjectNode.class);
        tree.put("message_type", type.name());
        return M.writeValueAsString(tree);
    }

    /**
     * The v1.1 finding, closed by contract v1.3 §2.2: {@code message_type} is outside the signature and a leave
     * {@code pl} has the shape of an owner delete, so an owner's {@code MEMBER_LEFT} envelope relabelled
     * {@code DELETE_CONVERSATION} used to verify (a forged «deleted by the owner»). The signed {@code pl.op} now binds
     * the type: a leave envelope sent as DELETE_CONVERSATION is REFUSED, and so is the reverse.
     */
    @Test
    void leaveEnvelopeSentAsDeleteConversation_isRefused_andTheReverse() throws Exception {
        LeaveConversationRequestBean leave = ChatCryptoUtils.getSignedLeaveConversationRequest(CONV, NONCE, TS, null,
                iwk, 0);
        DeleteConversationRequestBean del = ChatCryptoUtils.getSignedDeleteConversationRequest(CONV, NONCE, TS, null,
                iwk, 0);
        assertInstanceOf(LeaveConversationRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(leave)));
        assertInstanceOf(DeleteConversationRequestBean.class, ChatCryptoUtils.verifySignedMessage(wire(del)));
        assertNotEquals(leave.getSignature(), del.getSignature(), "op makes the signed bytes differ");

        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(relabel(leave, CHAT_MESSAGE_TYPES.DELETE_CONVERSATION)),
                "a leave envelope sent as DELETE_CONVERSATION must be refused");
        assertThrows(InvalidChatMessageSignatureException.class,
                () -> ChatCryptoUtils.verifySignedMessage(relabel(del, CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION)),
                "a delete envelope sent as LEAVE_CONVERSATION must be refused");
    }

    /** Every ordered pair among the six DR-078 types: an envelope relabelled to another type never verifies. */
    @Test
    void everyNewType_relabelledAsAnyOtherNewType_isRefused() throws Exception {
        java.util.Map<CHAT_MESSAGE_TYPES, SignedMessageBean> all = new java.util.LinkedHashMap<>();
        all.put(CHAT_MESSAGE_TYPES.DEREGISTER_USER, ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS, null,
                iwk, 0));
        all.put(CHAT_MESSAGE_TYPES.REACTIVATE_USER, ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS, null,
                "00".repeat(32), "ZW5jX2tleQ..", "RSA4096ENC", iwk, 0));
        all.put(CHAT_MESSAGE_TYPES.REQUEST_KEY_STATUS, ChatCryptoUtils.getSignedRequestKeyStatusRequest(
                java.util.List.of("a."), TS, null, iwk, 0));
        all.put(CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION, ChatCryptoUtils.getSignedLeaveConversationRequest(CONV, NONCE,
                TS, null, iwk, 0));
        all.put(CHAT_MESSAGE_TYPES.DELETE_CONVERSATION, ChatCryptoUtils.getSignedDeleteConversationRequest(CONV, NONCE,
                TS, null, iwk, 0));
        all.put(CHAT_MESSAGE_TYPES.RETRIEVE_CONVERSATION_EVENTS,
                ChatCryptoUtils.getSignedRetrieveConversationEventsRequest(CONV, 0L, TS, null, iwk, 0));
        int pairs = 0;
        for (var from : all.entrySet()) {
            assertEquals(from.getKey().name(), from.getValue().getMessageType());
            ChatCryptoUtils.verifySignedMessage(wire(from.getValue()));
            for (CHAT_MESSAGE_TYPES to : all.keySet()) {
                if (to == from.getKey()) {
                    continue;
                }
                String relabelled = relabel(from.getValue(), to);
                assertThrows(InvalidChatMessageSignatureException.class,
                        () -> ChatCryptoUtils.verifySignedMessage(relabelled), from.getKey() + " sent as " + to);
                pairs++;
            }
        }
        assertEquals(30, pairs);
    }

    /** A pl signed WITHOUT op, or with another type's op, is refused even though its signature is genuine. */
    @Test
    void signedPlWithMissingOrWrongOp_isRefused() throws Exception {
        LeaveConversationRequestBean leave = ChatCryptoUtils.getSignedLeaveConversationRequest(CONV, NONCE, TS, null,
                iwk, 0);
        for (String op : new String[]{null, CHAT_MESSAGE_TYPES.DELETE_CONVERSATION.name(), "leave_conversation"}) {
            leave.getPl().setOp(op);
            leave.setSignature(SimpleRequestHelper.signChatMessage(
                    SimpleRequestHelper.getCanonicalJson(leave.getPl()), iwk, 0));
            String w = wire(leave);
            assertThrows(InvalidChatMessageSignatureException.class, () -> ChatCryptoUtils.verifySignedMessage(w),
                    String.valueOf(op));
        }
    }

    @Test
    void events_sinceZeroIsEmitted_andTamperFails() throws Exception {
        RetrieveConversationEventsRequestBean req = ChatCryptoUtils.getSignedRetrieveConversationEventsRequest(CONV,
                0L, TS, null, iwk, 0);
        assertEquals("{\"conversation_hash_name\":\"" + CONV + "\",\"op\":\"RETRIEVE_CONVERSATION_EVENTS\",\"since\":0,\"ts\":1765360000500}",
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
