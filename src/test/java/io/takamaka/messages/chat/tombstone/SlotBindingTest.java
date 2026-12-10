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

import io.takamaka.messages.chat.core.NonceResponseBean;
import io.takamaka.messages.chat.core.SignedMessageBean;
import io.takamaka.messages.exception.ChatMessageException;
import io.takamaka.messages.utils.CHAT_MESSAGE_TYPES;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.ChatCryptoUtils.EnvelopeSlot;
import io.takamaka.wallet.InstanceWalletKeyStoreBCED25519;
import io.takamaka.wallet.InstanceWalletKeystoreInterface;
import io.takamaka.wallet.utils.TkmTextUtils;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract v1.4 (H-1): {@link ChatCryptoUtils#verifyForSlot} binds a served envelope to its slot — one
 * {@code message_type}, the expected signer, and the conversation for the conversation slots. Every slot is checked
 * for accept and for each way to reject.
 */
class SlotBindingTest {

    static final String CONV = "a1b2c3d4e5f6789012345678901234567890123456789012345678901234abcd";
    static final String OTHER_CONV = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff";
    static final NonceResponseBean NONCE = new NonceResponseBean("11111111-2222-3333-4444-555555555555",
            1_765_360_000_000L, 60_000L);
    static final long TS = 1_765_360_000_500L;
    static InstanceWalletKeystoreInterface iwk;
    static InstanceWalletKeystoreInterface other;
    static String me;
    static String otherPk;
    /** One genuine envelope per message type used by the slots, plus two non-slot types. */
    static final Map<CHAT_MESSAGE_TYPES, String> ENV = new EnumMap<>(CHAT_MESSAGE_TYPES.class);

    private static String wire(Object o) throws Exception {
        return TkmTextUtils.getJacksonMapper().writeValueAsString(o);
    }

    @BeforeAll
    static void envelopes() throws Exception {
        iwk = new InstanceWalletKeyStoreBCED25519("tombstone_slot_test_wallet", "superSecretPassword");
        other = new InstanceWalletKeyStoreBCED25519("tombstone_slot_other_wallet", "superSecretPassword");
        me = iwk.getPublicKeyAtIndexURL64(0);
        otherPk = other.getPublicKeyAtIndexURL64(0);
        ENV.put(CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION, wire(ChatCryptoUtils.getSignedLeaveConversationRequest(CONV,
                NONCE, TS, null, iwk, 0)));
        ENV.put(CHAT_MESSAGE_TYPES.DELETE_CONVERSATION, wire(ChatCryptoUtils.getSignedDeleteConversationRequest(CONV,
                NONCE, TS, null, iwk, 0)));
        ENV.put(CHAT_MESSAGE_TYPES.DEREGISTER_USER, wire(ChatCryptoUtils.getSignedDeregisterUserRequest(NONCE, TS,
                null, iwk, 0)));
        ENV.put(CHAT_MESSAGE_TYPES.REACTIVATE_USER, wire(ChatCryptoUtils.getSignedReactivateUserRequest(NONCE, TS + 1,
                null, "ab".repeat(32), "ZW5jX2tleQ..", "RSA4096ENC", iwk, 0)));
        ENV.put(CHAT_MESSAGE_TYPES.REGISTER_USER_SIGNED_REQUEST, wire(ChatCryptoUtils.getSignedRegisterUserRequest(
                NONCE, "ZW5jX2tleQ..", "RSA4096ENC", iwk, 0)));
        ENV.put(CHAT_MESSAGE_TYPES.RETRIEVE_CONVERSATION_EVENTS, wire(
                ChatCryptoUtils.getSignedRetrieveConversationEventsRequest(CONV, 0L, TS, null, iwk, 0)));
        ENV.put(CHAT_MESSAGE_TYPES.REQUEST_KEY_STATUS, wire(ChatCryptoUtils.getSignedRequestKeyStatusRequest(
                List.of(me), TS, null, iwk, 0)));
    }

    @Test
    void slotTable() {
        Map<EnvelopeSlot, CHAT_MESSAGE_TYPES> expected = new EnumMap<>(EnvelopeSlot.class);
        expected.put(EnvelopeSlot.EVENT_MEMBER_LEFT, CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION);
        expected.put(EnvelopeSlot.EVENT_MEMBER_DEREGISTERED, CHAT_MESSAGE_TYPES.DEREGISTER_USER);
        expected.put(EnvelopeSlot.EVENT_MEMBER_REACTIVATED, CHAT_MESSAGE_TYPES.REACTIVATE_USER);
        expected.put(EnvelopeSlot.REFUSAL_CONVERSATION_DELETED, CHAT_MESSAGE_TYPES.DELETE_CONVERSATION);
        expected.put(EnvelopeSlot.KEY_STATUS_DEREGISTRATION, CHAT_MESSAGE_TYPES.DEREGISTER_USER);
        expected.put(EnvelopeSlot.KEY_STATUS_REACTIVATION, CHAT_MESSAGE_TYPES.REACTIVATE_USER);
        expected.put(EnvelopeSlot.KEY_STATUS_REGISTRATION, CHAT_MESSAGE_TYPES.REGISTER_USER_SIGNED_REQUEST);
        assertEquals(expected.keySet(), java.util.EnumSet.allOf(EnvelopeSlot.class));
        for (EnvelopeSlot s : EnvelopeSlot.values()) {
            assertEquals(expected.get(s).name(), s.messageType(), s.name());
            assertEquals(s == EnvelopeSlot.EVENT_MEMBER_LEFT || s == EnvelopeSlot.REFUSAL_CONVERSATION_DELETED,
                    s.bindsConversation(), s.name());
        }
    }

    @Test
    void everySlot_acceptsItsOwnType_fromTheExpectedSigner() throws Exception {
        for (EnvelopeSlot s : EnvelopeSlot.values()) {
            String env = ENV.get(CHAT_MESSAGE_TYPES.valueOf(s.messageType()));
            SignedMessageBean b = ChatCryptoUtils.verifyForSlot(env, s, me, CONV);
            assertEquals(s.messageType(), b.getMessageType(), s.name());
            // the string form
            assertEquals(b, ChatCryptoUtils.verifyForSlot(env, s.messageType(), me,
                    s.bindsConversation() ? CONV : null), s.name());
        }
    }

    @Test
    void everySlot_rejectsEveryOtherType() throws Exception {
        int rejected = 0;
        for (EnvelopeSlot s : EnvelopeSlot.values()) {
            for (Map.Entry<CHAT_MESSAGE_TYPES, String> e : ENV.entrySet()) {
                if (e.getKey().name().equals(s.messageType())) {
                    continue;
                }
                assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(e.getValue(), s, me,
                        CONV), e.getKey() + " served as " + s);
                rejected++;
            }
        }
        assertEquals(7 * 6, rejected);
    }

    @Test
    void everySlot_rejectsAnotherSigner() throws Exception {
        for (EnvelopeSlot s : EnvelopeSlot.values()) {
            String env = ENV.get(CHAT_MESSAGE_TYPES.valueOf(s.messageType()));
            assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(env, s, otherPk, CONV),
                    s.name());
        }
    }

    @Test
    void conversationSlots_rejectAnotherConversation_andRequireOne() throws Exception {
        for (EnvelopeSlot s : EnvelopeSlot.values()) {
            if (!s.bindsConversation()) {
                continue;
            }
            String env = ENV.get(CHAT_MESSAGE_TYPES.valueOf(s.messageType()));
            assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(env, s, me, OTHER_CONV),
                    s.name());
            assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(env, s, me, null),
                    s.name());
        }
        // the string form: a type without a conversation hash is refused when one is expected
        assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(
                ENV.get(CHAT_MESSAGE_TYPES.DEREGISTER_USER), CHAT_MESSAGE_TYPES.DEREGISTER_USER.name(), me, CONV));
    }

    @Test
    void namedSlot_requiresASigner_andInvalidSignaturesStayRefused() throws Exception {
        String env = ENV.get(CHAT_MESSAGE_TYPES.DEREGISTER_USER);
        assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(env,
                EnvelopeSlot.KEY_STATUS_DEREGISTRATION, null, null));
        String tampered = env.replace("\"ts\":1765360000500", "\"ts\":1765360000501");
        assertTrue(!tampered.equals(env), "the ts literal must be present");
        assertThrows(ChatMessageException.class, () -> ChatCryptoUtils.verifyForSlot(tampered,
                EnvelopeSlot.KEY_STATUS_DEREGISTRATION, me, null));
        // the string form without signer binding still binds the type
        assertEquals(CHAT_MESSAGE_TYPES.DEREGISTER_USER.name(), ChatCryptoUtils.verifyForSlot(env,
                CHAT_MESSAGE_TYPES.DEREGISTER_USER.name(), null, null).getMessageType());
    }
}
