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
package io.takamaka.messages.vectors;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.takamaka.extra.beans.EncMessageBean;
import io.takamaka.messages.chat.constant.ChatServerEndpoints;
import io.takamaka.messages.chat.conversation.ConversationEventBean;
import io.takamaka.messages.chat.conversation.CreateConversationRequestBean;
import io.takamaka.messages.chat.conversation.DeleteConversationRequestBean;
import io.takamaka.messages.chat.conversation.DeleteConversationSignedContentBean;
import io.takamaka.messages.chat.conversation.LeaveConversationRequestBean;
import io.takamaka.messages.chat.conversation.LeaveConversationSignedContentBean;
import io.takamaka.messages.chat.conversation.RetrieveConversationEventsRequestBean;
import io.takamaka.messages.chat.conversation.RetrieveConversationEventsSignedContentBean;
import io.takamaka.messages.chat.conversation.TopicKeyDistributionItemBean;
import io.takamaka.messages.chat.conversation.TopicKeyDistributionMapBean;
import io.takamaka.messages.chat.core.ChatRefusal;
import io.takamaka.messages.chat.core.ChatRefusalCodes;
import io.takamaka.messages.chat.core.NonceResponseBean;
import io.takamaka.messages.chat.core.SignedContentTopicBean;
import io.takamaka.messages.chat.core.SignedMessageBean;
import io.takamaka.messages.chat.core.TombstoneResponseBean;
import io.takamaka.messages.chat.message.BasicMessageEncryptedContentBean;
import io.takamaka.messages.chat.message.BasicMessageRequestBean;
import io.takamaka.messages.chat.message.BasicMessageSignedContentBean;
import io.takamaka.messages.chat.message.MessageAction;
import io.takamaka.messages.chat.user.DeregisterUserRequestBean;
import io.takamaka.messages.chat.user.DeregisterUserSignedContentBean;
import io.takamaka.messages.chat.user.KeyStatusBean;
import io.takamaka.messages.chat.user.ReactivateUserRequestBean;
import io.takamaka.messages.chat.user.ReactivateUserSignedContentBean;
import io.takamaka.messages.chat.user.RegisterUserRequestBean;
import io.takamaka.messages.chat.user.RegisterUserRequestSignedContentBean;
import io.takamaka.messages.chat.user.RequestKeyStatusRequestBean;
import io.takamaka.messages.chat.user.RequestKeyStatusSignedContentBean;
import io.takamaka.messages.utils.CHAT_MESSAGE_TYPES;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.ChatCryptoUtils.EnvelopeSlot;
import io.takamaka.messages.utils.SimpleRequestHelper;
import io.takamaka.wallet.TkmCypherProviderBCED25519;
import io.takamaka.wallet.beans.TkmCypherBean;
import io.takamaka.wallet.utils.KeyContexts;
import io.takamaka.wallet.utils.SeedGenerator;
import io.takamaka.wallet.utils.SeededRandom;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator;
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.util.encoders.UrlBase64;
import org.erdtman.jcs.JsonCanonicalizer;

/**
 * Generator of {@code src/test/resources/deletion/java_deletion_tombstone_vectors.json}: DELETION_WIRE_CONTRACT v1.1
 * §9 (+ the operator's 2026-12-10 additions: {@code MESSAGE_PURGED}, {@code MEMBER_REACTIVATED}, the purged-message
 * fingerprint) in executable form. Deterministic: the Ed25519 key of the existing VoIP generator (same mnemonic, same
 * index), fixed nonces and times, Ed25519 is deterministic, no clock, no random IV.
 *
 * <p>Not a test (no {@code *Test} suffix). Regenerate deliberately with
 * {@code mvn -o test -Dtest=DeletionTombstoneVectorFileTest -Ddeletion.vectors.write=true}; otherwise
 * {@link DeletionTombstoneVectorFileTest} fails when the committed file differs from this output. The Dart port (74)
 * copies the file byte for byte; no generator writes into another repository.</p>
 *
 * <p>Sections: {@code requests} (§9.1: the six request types, with and without {@code aud}), {@code hash_chain}
 * (§9.2), {@code reactivation_chain} (v1.4: four delivery orders), {@code relabelled} (v1.3 §2.2: relabelled
 * envelopes, {@code "expect":"reject"}), {@code extra_key} (v1.4 strict beans, reject), {@code cross_slot} (v1.4 H-1, {@code verifyForSlot}), {@code key_status} / {@code conversation_events} / {@code tombstone_responses} (§9.3), {@code refusals} and
 * {@code not_refusals} (§9.4), {@code freshness} (§9.5), {@code purged_message_fingerprint}.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
public final class DeletionTombstoneVectorGenerator {

    private DeletionTombstoneVectorGenerator() {
    }

    /** The mnemonic and key index of {@code VoipTokenVectorGenerator}: the same deterministic signer. */
    static final List<String> MNEMONIC = Arrays.asList(
            "sample", "half", "mammal", "radar", "hold", "fit", "era", "dilemma",
            "manage", "movie", "razor", "saddle", "point", "dial", "sadness", "north",
            "item", "naive", "gate", "hockey", "sample", "script", "embark", "purse", "myth");
    static final int KEY_INDEX = 4;
    static final String ED25519 = KeyContexts.WalletCypher.Ed25519BC.name();
    static final String AUD = "rschat:test";
    static final String CONV = "a1b2c3d4e5f6789012345678901234567890123456789012345678901234abcd";
    static final String OTHER_CONV = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff";
    static final String OTHER_ADDRESS = "9xIsD_XELYretqJPxcXdDD1qIFGe5v-2mOktmIjRaTo.";

    static final long NONCE_TIME = 1_765_360_000_000L;
    static final long T_DEREG = 1_765_360_000_500L;
    static final long T_REACT = 1_765_360_100_000L;
    static final long T_DEREG_2 = 1_765_360_200_000L;
    static final long T_REACT_2 = 1_765_360_300_000L;
    static final long T_REQ = 1_765_360_400_000L;
    static final long SERVER_TIME = 1_765_360_400_123L;

    /** A fixed message signature (the V01 fixture's) for the purged-message fingerprint vector. */
    static final String PURGED_SIGNATURE =
            "dPFFxjUwiRfLa8pAMqzo1t5A2Behs1I4w7mm2-aa7j82LD8qyqLqn5n3Y32dpjgo2WRQ_uico5mCpSotQwkQCQ..";

    static final ObjectMapper M = new ObjectMapper();

    private static AsymmetricCipherKeyPair keyPair;
    static String signer;

    static NonceResponseBean nonce(int i) {
        return new NonceResponseBean(String.format("11111111-2222-3333-4444-%012d", i), NONCE_TIME + i, 60_000L);
    }

    static synchronized void initKey() throws Exception {
        if (keyPair == null) {
            SeedGenerator.init();
            String seed = SeedGenerator.generateSeedPWH(MNEMONIC);
            SeededRandom rnd = new SeededRandom(seed, KeyContexts.WALLET_KEY_CHAIN, KEY_INDEX + 1);
            Ed25519KeyPairGenerator gen = new Ed25519KeyPairGenerator();
            gen.init(new Ed25519KeyGenerationParameters(rnd));
            keyPair = gen.generateKeyPair();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            UrlBase64.encode(((Ed25519PublicKeyParameters) keyPair.getPublic()).getEncoded(), baos);
            signer = baos.toString(StandardCharsets.US_ASCII);
        }
    }

    static String sign(Object pl) throws Exception {
        TkmCypherBean s = TkmCypherProviderBCED25519.sign(keyPair, SimpleRequestHelper.getCanonicalJson(pl));
        if (!s.isValid()) {
            throw new IllegalStateException("sign failed", s.getEx());
        }
        return s.getSignature();
    }

    static String jcs(JsonNode n) throws Exception {
        return new JsonCanonicalizer(M.writeValueAsString(n)).getEncodedString();
    }

    /** The verbatim (compact) JSON a server stores and hands back for an envelope. */
    static String verbatim(Object envelope) throws Exception {
        return M.writeValueAsString(envelope);
    }

    // ---- builders of the six requests (the same shapes ChatCryptoUtils' builders produce) ----------------------

    static DeregisterUserRequestBean deregister(NonceResponseBean n, long ts, String aud) throws Exception {
        DeregisterUserSignedContentBean pl = new DeregisterUserSignedContentBean(CHAT_MESSAGE_TYPES.DEREGISTER_USER.name(), n, ts, aud);
        return new DeregisterUserRequestBean(pl, signer, sign(pl), CHAT_MESSAGE_TYPES.DEREGISTER_USER.name(), ED25519);
    }

    static ReactivateUserRequestBean reactivate(NonceResponseBean n, long ts, String aud, String reactivates)
            throws Exception {
        // v1.4 (Q-5): the registration travels inside the signed pl, same key, same nonce
        ReactivateUserSignedContentBean pl = new ReactivateUserSignedContentBean(
                CHAT_MESSAGE_TYPES.REACTIVATE_USER.name(), n, ts, aud, Boolean.TRUE, reactivates, registration(n));
        return new ReactivateUserRequestBean(pl, signer, sign(pl), CHAT_MESSAGE_TYPES.REACTIVATE_USER.name(), ED25519);
    }

    static RequestKeyStatusRequestBean keyStatus(long ts, String aud) throws Exception {
        RequestKeyStatusSignedContentBean pl = new RequestKeyStatusSignedContentBean(CHAT_MESSAGE_TYPES.REQUEST_KEY_STATUS.name(), List.of(signer, OTHER_ADDRESS), ts,
                aud);
        return new RequestKeyStatusRequestBean(pl, signer, sign(pl), CHAT_MESSAGE_TYPES.REQUEST_KEY_STATUS.name(),
                ED25519);
    }

    static LeaveConversationRequestBean leave(NonceResponseBean n, long ts, String aud) throws Exception {
        LeaveConversationSignedContentBean pl = new LeaveConversationSignedContentBean(CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION.name(), CONV, n, ts, aud);
        return new LeaveConversationRequestBean(pl, signer, sign(pl), CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION.name(),
                ED25519);
    }

    static DeleteConversationRequestBean delete(NonceResponseBean n, long ts, String aud) throws Exception {
        DeleteConversationSignedContentBean pl = new DeleteConversationSignedContentBean(CHAT_MESSAGE_TYPES.DELETE_CONVERSATION.name(), CONV, n, ts, aud);
        return new DeleteConversationRequestBean(pl, signer, sign(pl), CHAT_MESSAGE_TYPES.DELETE_CONVERSATION.name(),
                ED25519);
    }

    static RetrieveConversationEventsRequestBean events(long since, long ts, String aud) throws Exception {
        RetrieveConversationEventsSignedContentBean pl = new RetrieveConversationEventsSignedContentBean(CHAT_MESSAGE_TYPES.RETRIEVE_CONVERSATION_EVENTS.name(), CONV, since,
                ts, aud);
        return new RetrieveConversationEventsRequestBean(pl, signer, sign(pl),
                CHAT_MESSAGE_TYPES.RETRIEVE_CONVERSATION_EVENTS.name(), ED25519);
    }

    static Object plOf(SignedMessageBean e) {
        if (e instanceof DeregisterUserRequestBean b) {
            return b.getPl();
        } else if (e instanceof ReactivateUserRequestBean b) {
            return b.getPl();
        } else if (e instanceof RequestKeyStatusRequestBean b) {
            return b.getPl();
        } else if (e instanceof LeaveConversationRequestBean b) {
            return b.getPl();
        } else if (e instanceof DeleteConversationRequestBean b) {
            return b.getPl();
        } else if (e instanceof RetrieveConversationEventsRequestBean b) {
            return b.getPl();
        } else if (e instanceof BasicMessageRequestBean b) {
            return b.getBasicMessageSignedContentBean();
        } else if (e instanceof CreateConversationRequestBean b) {
            return b.getTopic();
        } else if (e instanceof RegisterUserRequestBean b) {
            return b.getRegisterUserRequestSignedContentBean();
        }
        throw new IllegalArgumentException(e.getClass().getName());
    }

    /** One signed case: pl, pl_canonical, signature, envelope, envelope_canonical, envelope_hash. */
    static ObjectNode signedCase(ArrayNode out, String name, String route, SignedMessageBean e) throws Exception {
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("message_type", e.getMessageType());
        if (route != null) {
            c.put("route", route);
        }
        Object pl = plOf(e);
        c.set("pl", M.valueToTree(pl));
        c.put("pl_canonical", SimpleRequestHelper.getCanonicalJson(pl));
        c.put("signature", e.getSignature());
        c.set("envelope", M.valueToTree(e));
        c.put("envelope_canonical", SimpleRequestHelper.getCanonicalJson(e));
        c.put("envelope_hash", ChatCryptoUtils.envelopeHash(e));
        // the Java reference verdict at generation time (re-checked by the file test)
        ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(e));
        c.put("verifies", true);
        return c;
    }

    // ---- §9.5 fixed encrypted payloads (the V01 fixture's; never decrypted here) -----------------------------

    static EncMessageBean enc(String em0, String em1) throws Exception {
        ObjectNode n = M.createObjectNode();
        n.put("pa", "PBKDF2WithHmacSHA512");
        n.put("it", 20000);
        n.put("tr", "AES/CBC/PKCS5Padding");
        n.put("ka", "AES");
        n.put("tv", "v0_1_a");
        n.put("kl", 256);
        n.put("ec", "UTF-8");
        n.putArray("em").add(em0).add(em1);
        return M.treeToValue(n, EncMessageBean.class);
    }

    static EncMessageBean messageEnc() throws Exception {
        return enc("5DTL8l1kuequkbFDMOzHMg..", "8nGd69CKMgBmnEAnwbuC7ofJwXogwQOLWfCcQq0giqo.");
    }

    static BasicMessageRequestBean message(Long ts) throws Exception {
        BasicMessageSignedContentBean pl = ts == null
                ? new BasicMessageSignedContentBean(CONV, null, messageEnc())
                : new BasicMessageSignedContentBean(CONV, null, messageEnc(), ts);
        return new BasicMessageRequestBean(pl, signer, sign(pl), CHAT_MESSAGE_TYPES.TOPIC_MESSAGE.name(), ED25519);
    }

    static CreateConversationRequestBean creation(Long ts) throws Exception {
        Map<String, TopicKeyDistributionItemBean> members = new TreeMap<>();
        members.put(signer, new TopicKeyDistributionItemBean(
                "0f1e2d3c4b5a69788796a5b4c3d2e1f00f1e2d3c4b5a69788796a5b4c3d2e1f0", "ZW5jX2tleV9maXh0dXJl"));
        members.put(OTHER_ADDRESS, new TopicKeyDistributionItemBean(
                "f0e1d2c3b4a5968778695a4b3c2d1e0ff0e1d2c3b4a5968778695a4b3c2d1e0f", "b3RoZXJfZW5jX2tleQ.."));
        EncMessageBean description = enc("q83vEjRWeJCrze8SNFZ4kA..", "dG9waWNfdGl0bGVfa2V5X2JlYW5fZml4dHVyZQ..");
        SignedContentTopicBean topic = ts == null
                ? new SignedContentTopicBean("c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00",
                        "dG9waWNfc3ltbWV0cmljX2tleV9zaWduYXR1cmU.", description, new TopicKeyDistributionMapBean(members))
                : new SignedContentTopicBean("c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00",
                        "dG9waWNfc3ltbWV0cmljX2tleV9zaWduYXR1cmU.", description, new TopicKeyDistributionMapBean(members),
                        ts);
        return new CreateConversationRequestBean(topic, signer, sign(topic), CHAT_MESSAGE_TYPES.TOPIC_CREATION.name(),
                ED25519);
    }

    static RegisterUserRequestBean registration(NonceResponseBean n) throws Exception {
        RegisterUserRequestSignedContentBean pl = new RegisterUserRequestSignedContentBean(n,
                "cmVnaXN0cmF0aW9uX2VuY3J5cHRpb25fcHVibGljX2tleV9maXh0dXJl", "RSA4096ENC");
        return new RegisterUserRequestBean(pl, signer, sign(pl),
                CHAT_MESSAGE_TYPES.REGISTER_USER_SIGNED_REQUEST.name(), ED25519);
    }

    /** One served envelope checked for a slot; the Java reference verdict of verifyForSlot is recorded. */
    static void slotCase(ArrayNode out, String name, EnvelopeSlot slot, String envelope, String conversationHash)
            throws Exception {
        String verdict;
        try {
            ChatCryptoUtils.verifyForSlot(envelope, slot, signer, conversationHash);
            verdict = "accept";
        } catch (io.takamaka.messages.exception.ChatMessageException ex) {
            verdict = "reject";
        }
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("slot", slot.name());
        c.put("expected_message_type", slot.messageType());
        c.put("expected_from", signer);
        if (conversationHash != null) {
            c.put("expected_conversation_hash", conversationHash);
        }
        c.put("envelope", envelope);
        c.put("expect", verdict);
    }

    /**
     * The client-side state of one contact address in the reactivation chain (contract v1.4.1 §13 M-1): verified
     * envelopes are applied in ts order; a reactivation naming a deregistration not seen yet is KEPT (pending) and
     * re-evaluated when a deregistration arrives; one naming a seen-but-not-stored deregistration is dropped (stale).
     */
    static final class ChainState {

        String status;
        String storedHash;
        Long deregTs;
        Long reactTs;
        final java.util.Set<String> seenHashes = new java.util.TreeSet<>();
        final Map<String, ReactivateUserRequestBean> pending = new java.util.LinkedHashMap<>();

        static ChainState registered() {
            ChainState s = new ChainState();
            s.status = ChatRefusalCodes.KeyStatus.REGISTERED;
            return s;
        }

        static ChainState sawDeregistration(String hash, long ts) {
            ChainState s = new ChainState();
            s.status = ChatRefusalCodes.KeyStatus.DEREGISTERED;
            s.storedHash = hash;
            s.deregTs = ts;
            s.seenHashes.add(hash);
            return s;
        }

        ObjectNode toNode() {
            ObjectNode n = M.createObjectNode();
            n.put("status", status);
            if (storedHash == null) {
                n.putNull("stored_hash");
            } else {
                n.put("stored_hash", storedHash);
            }
            if (deregTs == null) {
                n.putNull("deregistration_ts");
            } else {
                n.put("deregistration_ts", deregTs);
            }
            if (reactTs == null) {
                n.putNull("reactivation_ts");
            } else {
                n.put("reactivation_ts", reactTs);
            }
            ArrayNode p = n.putArray("pending_reactivations");
            pending.keySet().forEach(p::add);
            return n;
        }

        private boolean accepts(ReactivateUserRequestBean r) {
            return ChatRefusalCodes.KeyStatus.DEREGISTERED.equals(status) && storedHash != null
                    && storedHash.equals(r.getPl().getReactivates()) && r.getPl().getTs() > deregTs;
        }

        /**
         * Apply one verified envelope.
         *
         * @return {@code accepted}, {@code pending}, and the ids of pending reactivations applied at this step
         */
        ObjectNode apply(String id, SignedMessageBean e) throws Exception {
            ObjectNode r = M.createObjectNode();
            ArrayNode applied = M.createArrayNode();
            if (e instanceof DeregisterUserRequestBean d) {
                long ts = d.getPl().getTs();
                String h = ChatCryptoUtils.envelopeHash(d);
                seenHashes.add(h);
                boolean accepted = !((reactTs != null && ts <= reactTs) || (deregTs != null && ts <= deregTs));
                if (accepted) {
                    storedHash = h;
                    deregTs = ts;
                    status = ChatRefusalCodes.KeyStatus.DEREGISTERED;
                }
                r.put("accepted", accepted);
                r.put("pending", false);
                // re-evaluate the kept reactivations, in ts order
                List<Map.Entry<String, ReactivateUserRequestBean>> kept = new java.util.ArrayList<>(pending.entrySet());
                kept.sort(java.util.Comparator.comparing(x -> x.getValue().getPl().getTs()));
                for (Map.Entry<String, ReactivateUserRequestBean> k : kept) {
                    if (!seenHashes.contains(k.getValue().getPl().getReactivates())) {
                        continue; // still names a deregistration not seen yet
                    }
                    pending.remove(k.getKey());
                    if (accepts(k.getValue())) {
                        status = ChatRefusalCodes.KeyStatus.REGISTERED;
                        reactTs = k.getValue().getPl().getTs();
                        applied.add(k.getKey());
                    }
                }
            } else {
                ReactivateUserRequestBean react = (ReactivateUserRequestBean) e;
                boolean accepted = accepts(react);
                boolean kept = !accepted && !seenHashes.contains(react.getPl().getReactivates());
                if (accepted) {
                    status = ChatRefusalCodes.KeyStatus.REGISTERED;
                    reactTs = react.getPl().getTs();
                } else if (kept) {
                    pending.put(id, react);
                }
                r.put("accepted", accepted);
                r.put("pending", kept);
            }
            r.set("applied_pending", applied);
            return r;
        }
    }

    static void chainOrder(ArrayNode out, String name, ChainState state, Map<String, SignedMessageBean> env,
            String... sequence) throws Exception {
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.set("initial", state.toNode());
        ArrayNode seq = c.putArray("sequence");
        ArrayNode steps = c.putArray("steps");
        for (String id : sequence) {
            seq.add(id);
            SignedMessageBean e = env.get(id);
            EnvelopeSlot slot = e instanceof DeregisterUserRequestBean
                    ? EnvelopeSlot.KEY_STATUS_DEREGISTRATION : EnvelopeSlot.KEY_STATUS_REACTIVATION;
            ChatCryptoUtils.verifyForSlot(verbatim(e), slot, signer, null);
            ObjectNode result = state.apply(id, e);
            ObjectNode s = steps.addObject();
            s.put("envelope", id);
            s.setAll(result);
            s.setAll(state.toNode());
        }
        c.set("final", state.toNode());
    }

    /** A genuine envelope with ONE unsigned extra key (top level or inside pl): a strict verifier must reject it. */
    static void extraKeyCase(ArrayNode out, String name, SignedMessageBean e, boolean insidePl) throws Exception {
        ObjectNode env = M.valueToTree(e);
        ((ObjectNode) (insidePl ? env.get("pl") : env)).put("x_extra", "1");
        try {
            ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(env));
            throw new IllegalStateException(name + ": an envelope with an unknown key verified");
        } catch (io.takamaka.messages.exception.InvalidChatMessageSignatureException expected) {
            // the Java reference verdict
        }
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("where", insidePl ? "pl" : "envelope");
        c.put("extra_key", "x_extra");
        c.set("envelope", env);
        c.put("expect", "reject");
        c.put("reason", "strict beans: unknown key");
    }

    /** A genuinely signed envelope whose (unsigned) message_type was changed: every verifier must reject it. */
    static void relabelledCase(ArrayNode out, String name, SignedMessageBean e, CHAT_MESSAGE_TYPES as)
            throws Exception {
        ObjectNode env = M.valueToTree(e);
        env.put("message_type", as.name());
        try {
            ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(env));
            throw new IllegalStateException(name + ": a relabelled envelope verified");
        } catch (io.takamaka.messages.exception.InvalidChatMessageSignatureException expected) {
            // the Java reference verdict
        }
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("signed_as", e.getMessageType());
        c.put("relabelled_as", as.name());
        c.set("envelope", env);
        c.put("expect", "reject");
        c.put("reason", "pl.op != message_type");
    }

    static ObjectNode beanCase(ArrayNode out, String name, Object bean) throws Exception {
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.set("bean", M.valueToTree(bean));
        c.put("json", M.writeValueAsString(bean));
        return c;
    }

    static void refusal(ArrayNode out, String name, ChatRefusal r) throws Exception {
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("code", r.getCode());
        c.put("text", r.format());
        c.set("parsed", M.valueToTree(r));
    }

    /**
     * The file content.
     *
     * @return the pretty-printed JSON, LF line ends, trailing newline
     * @throws Exception on any failure
     */
    public static String render() throws Exception {
        initKey();
        ObjectNode root = M.createObjectNode();
        root.put("version", "1.0.0");
        root.put("generated_by", "DeletionTombstoneVectorGenerator.java");
        root.put("source", "Messages (Java reference)");
        root.put("contract", "DELETION_WIRE_CONTRACT v1.1 (DR-078) + operator 2026-12-10: MESSAGE_PURGED, "
                + "MEMBER_REACTIVATED, purged-message fingerprint");
        root.put("contract_version", "v1.4: pl.op = message_type (§2.2, v1.3); one-call reactivation with registration "
                + "inside pl (Q-5); slot binding with verifyForSlot (H-1)");
        root.put("signature_scope", "Ed25519 over RFC 8785 JCS of pl only; message_type is NOT signed, so every new "
                + "pl carries op = message_type and a verifier refuses a missing or different op");
        root.put("envelope_hash", "SHA3-256 of the UTF-8 JCS form of the complete envelope, lowercase hex");
        ObjectNode signerNode = root.putObject("signer");
        signerNode.put("derivation", "VoipTokenVectorGenerator.MNEMONIC, index " + KEY_INDEX);
        signerNode.put("public_key", signer);
        root.put("aud", AUD);
        root.put("conversation_hash_name", CONV);

        // ---- §9.1 the six requests, with and without aud
        ArrayNode requests = root.putArray("requests");
        DeregisterUserRequestBean dereg = deregister(nonce(1), T_DEREG, null);
        String h1 = ChatCryptoUtils.envelopeHash(dereg);
        ReactivateUserRequestBean react = reactivate(nonce(2), T_REACT, null, h1);
        LeaveConversationRequestBean leave = leave(nonce(3), T_REQ, null);
        DeleteConversationRequestBean delete = delete(nonce(4), T_REQ, null);
        signedCase(requests, "deregister_user", ChatServerEndpoints.DEREGISTER_USER, dereg);
        signedCase(requests, "deregister_user_aud", ChatServerEndpoints.DEREGISTER_USER,
                deregister(nonce(1), T_DEREG, AUD));
        signedCase(requests, "reactivate_user", ChatServerEndpoints.REACTIVATE_USER, react);
        signedCase(requests, "reactivate_user_aud", ChatServerEndpoints.REACTIVATE_USER,
                reactivate(nonce(2), T_REACT, AUD, h1));
        signedCase(requests, "request_key_status", ChatServerEndpoints.REQUEST_KEY_STATUS, keyStatus(T_REQ, null));
        signedCase(requests, "request_key_status_aud", ChatServerEndpoints.REQUEST_KEY_STATUS, keyStatus(T_REQ, AUD));
        signedCase(requests, "leave_conversation", ChatServerEndpoints.LEAVE_CONVERSATION, leave);
        signedCase(requests, "leave_conversation_aud", ChatServerEndpoints.LEAVE_CONVERSATION,
                leave(nonce(3), T_REQ, AUD));
        signedCase(requests, "delete_conversation", ChatServerEndpoints.DELETE_CONVERSATION, delete);
        signedCase(requests, "delete_conversation_aud", ChatServerEndpoints.DELETE_CONVERSATION,
                delete(nonce(4), T_REQ, AUD));
        signedCase(requests, "retrieve_conversation_events", ChatServerEndpoints.RETRIEVE_CONVERSATION_EVENTS,
                events(0L, T_REQ, null));
        signedCase(requests, "retrieve_conversation_events_aud", ChatServerEndpoints.RETRIEVE_CONVERSATION_EVENTS,
                events(SERVER_TIME, T_REQ, AUD));

        // ---- v1.3 §2.2: a genuine envelope relabelled as another type must be refused (pl.op != message_type)
        ArrayNode relabelled = root.putArray("relabelled");
        relabelledCase(relabelled, "leave_sent_as_delete_conversation", leave, CHAT_MESSAGE_TYPES.DELETE_CONVERSATION);
        relabelledCase(relabelled, "delete_sent_as_leave_conversation", delete, CHAT_MESSAGE_TYPES.LEAVE_CONVERSATION);

        // ---- v1.4 (Iris §7.299 M-1): the new envelopes and pl are STRICT; one unsigned extra key is refused
        ArrayNode extraKey = root.putArray("extra_key");
        extraKeyCase(extraKey, "leave_with_an_extra_key_at_the_top_level", leave, false);
        extraKeyCase(extraKey, "leave_with_an_extra_key_inside_pl", leave, true);

        // ---- §9.2 the hash chain: a reactivation names the LATEST deregistration
        ObjectNode chain = root.putObject("hash_chain");
        chain.put("rule", "accept a reactivation only if it verifies under the address, reactivates == the stored "
                + "tombstone hash, and its pl.ts > the deregistration's pl.ts");
        ArrayNode steps = chain.putArray("steps");
        DeregisterUserRequestBean dereg2 = deregister(nonce(5), T_DEREG_2, null);
        String h2 = ChatCryptoUtils.envelopeHash(dereg2);
        signedCase(steps, "1_deregistration", ChatServerEndpoints.DEREGISTER_USER, dereg);
        signedCase(steps, "2_reactivation_names_1", ChatServerEndpoints.REACTIVATE_USER, react)
                .put("expected", "OK");
        signedCase(steps, "3_deregistration_again", ChatServerEndpoints.DEREGISTER_USER, dereg2);
        signedCase(steps, "4_reactivation_names_stale_1", ChatServerEndpoints.REACTIVATE_USER,
                reactivate(nonce(6), T_REACT_2, null, h1)).put("expected", ChatRefusalCodes.REACTIVATION_MISMATCH);
        ReactivateUserRequestBean react2 = reactivate(nonce(7), T_REACT_2, null, h2);
        signedCase(steps, "5_reactivation_names_latest_3", ChatServerEndpoints.REACTIVATE_USER, react2)
                .put("expected", "OK");
        chain.put("deregistration_hash_1", h1);
        chain.put("deregistration_hash_3", h2);

        // ---- v1.4: the client-side reactivation chain, served in four orders
        ObjectNode rc = root.putObject("reactivation_chain");
        rc.put("rule", "contract v1.4.1 §13 M-1: verified envelopes are applied in ts order; a verified "
                + "DEREGISTER_USER replaces the stored hash unless its ts <= the stored deregistration's ts or <= the "
                + "last accepted reactivation's ts; a REACTIVATE_USER is accepted only while DEREGISTERED, when "
                + "reactivates == the stored hash and its ts > the stored deregistration's ts; a reactivation naming a "
                + "deregistration not seen yet is KEPT (pending) and re-evaluated when a deregistration arrives");
        rc.put("address", signer);
        rc.put("slots", "D* via KEY_STATUS_DEREGISTRATION, R* via KEY_STATUS_REACTIVATION, expected_from = address");
        ObjectNode envs = rc.putObject("envelopes");
        Map<String, SignedMessageBean> chainEnv = new java.util.LinkedHashMap<>();
        chainEnv.put("D1", dereg);
        chainEnv.put("R1", react);
        chainEnv.put("D2", dereg2);
        chainEnv.put("R2", react2);
        for (Map.Entry<String, SignedMessageBean> e : chainEnv.entrySet()) {
            envs.put(e.getKey(), verbatim(e.getValue()));
        }
        ObjectNode hashes = rc.putObject("hashes");
        hashes.put("D1", h1);
        hashes.put("D2", h2);
        ArrayNode orders = rc.putArray("orders");
        chainOrder(orders, "in_order", ChainState.registered(), chainEnv, "D1", "R1", "D2", "R2");
        chainOrder(orders, "r2_before_d2", ChainState.registered(), chainEnv, "D1", "R1", "R2", "D2");
        chainOrder(orders, "d1_replayed_after_r2", ChainState.registered(), chainEnv, "D1", "R1", "D2", "R2", "D1");
        chainOrder(orders, "only_d2_r2_to_a_client_that_saw_d1", ChainState.sawDeregistration(h1, T_DEREG), chainEnv,
                "D2", "R2");

        // ---- v1.4 (H-1): each served envelope is checked for its slot (type, signer, conversation)
        ArrayNode crossSlot = root.putArray("cross_slot");
        String regJson = verbatim(registration(nonce(8)));
        slotCase(crossSlot, "member_left_accepts_leave", EnvelopeSlot.EVENT_MEMBER_LEFT, verbatim(leave), CONV);
        slotCase(crossSlot, "member_deregistered_accepts_deregistration", EnvelopeSlot.EVENT_MEMBER_DEREGISTERED,
                verbatim(dereg), null);
        slotCase(crossSlot, "member_reactivated_accepts_reactivation", EnvelopeSlot.EVENT_MEMBER_REACTIVATED,
                verbatim(react), null);
        slotCase(crossSlot, "conversation_deleted_accepts_owner_delete", EnvelopeSlot.REFUSAL_CONVERSATION_DELETED,
                verbatim(delete), CONV);
        slotCase(crossSlot, "key_status_deregistration_accepts_deregistration",
                EnvelopeSlot.KEY_STATUS_DEREGISTRATION, verbatim(dereg), null);
        slotCase(crossSlot, "key_status_reactivation_accepts_reactivation", EnvelopeSlot.KEY_STATUS_REACTIVATION,
                verbatim(react), null);
        slotCase(crossSlot, "key_status_registration_accepts_registration", EnvelopeSlot.KEY_STATUS_REGISTRATION,
                regJson, null);
        slotCase(crossSlot, "retrieve_events_served_as_member_left", EnvelopeSlot.EVENT_MEMBER_LEFT,
                verbatim(events(0L, T_REQ, null)), CONV);
        slotCase(crossSlot, "request_key_status_served_as_member_deregistered",
                EnvelopeSlot.EVENT_MEMBER_DEREGISTERED, verbatim(keyStatus(T_REQ, null)), null);
        slotCase(crossSlot, "leave_served_as_conversation_deleted", EnvelopeSlot.REFUSAL_CONVERSATION_DELETED,
                verbatim(leave), CONV);
        slotCase(crossSlot, "delete_with_the_wrong_conversation_hash", EnvelopeSlot.REFUSAL_CONVERSATION_DELETED,
                verbatim(delete), OTHER_CONV);

        // ---- §9.3 KeyStatusBean (each state), ConversationEventBean (each type), TombstoneResponseBean
        ArrayNode keyStatus = root.putArray("key_status");
        beanCase(keyStatus, "registered", new KeyStatusBean(signer, ChatRefusalCodes.KeyStatus.REGISTERED, T_DEREG - 1,
                regJson, null, null, null));
        beanCase(keyStatus, "deregistered", new KeyStatusBean(signer, ChatRefusalCodes.KeyStatus.DEREGISTERED,
                T_DEREG_2, null, verbatim(dereg2), h2, null));
        beanCase(keyStatus, "deregistered_with_reactivation_pending", new KeyStatusBean(signer,
                ChatRefusalCodes.KeyStatus.DEREGISTERED, T_REACT_2, null, verbatim(dereg2), h2, verbatim(react2)));
        beanCase(keyStatus, "registered_after_reactivation", new KeyStatusBean(signer,
                ChatRefusalCodes.KeyStatus.REGISTERED, T_REACT_2 + 1, regJson, verbatim(dereg2), h2,
                verbatim(react2)));
        beanCase(keyStatus, "inactive", new KeyStatusBean(signer, ChatRefusalCodes.KeyStatus.INACTIVE, T_REQ, null,
                null, null, null));
        beanCase(keyStatus, "unknown", new KeyStatusBean(OTHER_ADDRESS, ChatRefusalCodes.KeyStatus.UNKNOWN, null, null,
                null, null, null));

        ArrayNode events = root.putArray("conversation_events");
        beanCase(events, "member_left", new ConversationEventBean(ChatRefusalCodes.EventType.MEMBER_LEFT, CONV, signer,
                T_REQ + 10, verbatim(leave)));
        beanCase(events, "member_deregistered", new ConversationEventBean(
                ChatRefusalCodes.EventType.MEMBER_DEREGISTERED, CONV, signer, T_DEREG + 10, verbatim(dereg)));
        beanCase(events, "member_reactivated", new ConversationEventBean(
                ChatRefusalCodes.EventType.MEMBER_REACTIVATED, CONV, signer, T_REACT + 10, verbatim(react)));

        ArrayNode responses = root.putArray("tombstone_responses");
        beanCase(responses, "deregister_success", TombstoneResponseBean.ok(SERVER_TIME, T_DEREG + 10, h1));
        TombstoneResponseBean leaveOk = TombstoneResponseBean.ok(SERVER_TIME, T_REQ + 10,
                ChatCryptoUtils.envelopeHash(leave));
        leaveOk.setPurged(new TombstoneResponseBean.Purged(12L, 3L, 4L, 5L));
        leaveOk.setConversationDeleted(Boolean.FALSE);
        beanCase(responses, "leave_success", leaveOk);
        TombstoneResponseBean lastLeave = TombstoneResponseBean.ok(SERVER_TIME, T_REQ + 10,
                ChatCryptoUtils.envelopeHash(leave));
        lastLeave.setPurged(new TombstoneResponseBean.Purged(1L, 0L, 0L, 2L));
        lastLeave.setConversationDeleted(Boolean.TRUE);
        beanCase(responses, "leave_success_last_member", lastLeave);
        ChatRefusal mismatch = ChatRefusal.of(ChatRefusalCodes.REACTIVATION_MISMATCH, SERVER_TIME);
        mismatch.setDeregistrationHash(h2);
        mismatch.setSince(T_DEREG_2);
        beanCase(responses, "reactivate_failure_mismatch", TombstoneResponseBean.refused(mismatch));
        beanCase(responses, "delete_failure_not_owner", TombstoneResponseBean.refused(
                ChatRefusal.of(ChatRefusalCodes.NOT_CONVERSATION_OWNER, SERVER_TIME)));

        // ---- §9.4 TKM-REFUSAL: strings for every §6.1 code; legacy texts are not refusals
        ArrayNode refusals = root.putArray("refusals");
        for (String code : ChatRefusalCodes.all()) {
            ChatRefusal r = ChatRefusal.of(code, SERVER_TIME);
            switch (code) {
                case ChatRefusalCodes.DEREGISTERED -> {
                    r.setSince(T_DEREG_2);
                    r.setDeregistrationHash(h2);
                }
                case ChatRefusalCodes.REACTIVATION_MISMATCH -> {
                    r.setDeregistrationHash(h2);
                    r.setSince(T_DEREG_2);
                }
                case ChatRefusalCodes.MEMBER_DEREGISTERED ->
                    r.setMembers(List.of(OTHER_ADDRESS));
                case ChatRefusalCodes.MEMBER_LEFT -> {
                    r.setMembers(List.of(OTHER_ADDRESS, signer));
                    r.setReasons(List.of(ChatRefusalCodes.LeftReason.LEFT, ChatRefusalCodes.LeftReason.DEREGISTERED));
                }
                case ChatRefusalCodes.ALREADY_LEFT ->
                    r.setSince(T_REQ + 10);
                case ChatRefusalCodes.CONVERSATION_DELETED -> {
                    r.setReason(ChatRefusalCodes.TombstoneReason.OWNER_DELETED);
                    r.setDeletedAt(T_REQ + 20);
                    r.setEnvelope(verbatim(delete));
                }
                default -> {
                }
            }
            refusal(refusals, code.toLowerCase(java.util.Locale.ROOT), r);
        }
        ChatRefusal allLeft = ChatRefusal.of(ChatRefusalCodes.CONVERSATION_DELETED, SERVER_TIME);
        allLeft.setReason(ChatRefusalCodes.TombstoneReason.ALL_LEFT);
        allLeft.setDeletedAt(T_REQ + 30);
        refusal(refusals, "conversation_deleted_all_left", allLeft);

        ArrayNode notRefusals = root.putArray("not_refusals");
        for (String[] t : new String[][]{
            {"legacy_free_text", "invalid message signature"},
            {"legacy_not_registered", "user not registered"},
            {"prefix_not_first", "error: TKM-REFUSAL:{\"code\":\"NOT_MEMBER\",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123}"},
            {"leading_space", " TKM-REFUSAL:{\"code\":\"NOT_MEMBER\",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123}"},
            {"prefix_without_colon", "TKM-REFUSAL {\"code\":\"NOT_MEMBER\"}"},
            {"lowercase_prefix", "tkm-refusal:{\"code\":\"NOT_MEMBER\"}"},
            {"empty_after_prefix", "TKM-REFUSAL:"},
            {"bad_json", "TKM-REFUSAL:{\"code\":"},
            {"not_an_object", "TKM-REFUSAL:[\"NOT_MEMBER\"]"},
            {"no_code", "TKM-REFUSAL:{\"key\":\"chat.refusal.notMember\",\"server_time\":1765360400123}"},
            {"trailing_text", "TKM-REFUSAL:{\"code\":\"NOT_MEMBER\"} and more"},
            // Iris §7.301 L-8 / M-3: '{' right after the colon, and the code matched exactly, untrimmed
            {"space_after_colon", "TKM-REFUSAL: {\"code\":\"NOT_MEMBER\",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123}"},
            {"padded_code", "TKM-REFUSAL:{\"code\":\" NOT_MEMBER \",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123}"},
            {"lowercase_code", "TKM-REFUSAL:{\"code\":\"not_member\",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123}"},
            // nothing after the object, not even whitespace (agreed with the Dart parser)
            {"trailing_newline", "TKM-REFUSAL:{\"code\":\"NOT_MEMBER\",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123}\n"},
            {"trailing_space", "TKM-REFUSAL:{\"code\":\"NOT_MEMBER\",\"key\":\"chat.refusal.notMember\","
                + "\"server_time\":1765360400123} "}}) {
            ObjectNode c = notRefusals.addObject();
            c.put("name", t[0]);
            c.put("text", t[1]);
        }

        // ---- §9.5 freshness: ordinary message and creation, legacy (no ts) and with ts; share_history
        ArrayNode fresh = root.putArray("freshness");
        ObjectNode legacyMsg = signedCase(fresh, "message_legacy_no_ts", ChatServerEndpoints.SUBMIT_MESSAGE, message(null));
        ObjectNode legacyPl = M.createObjectNode();
        legacyPl.put("conversation_hash_name", CONV);
        legacyPl.putNull("cited_users");
        legacyPl.set("encrypted_content", M.valueToTree(messageEnc()));
        legacyMsg.put("pl_canonical_1_16", jcs(legacyPl));
        signedCase(fresh, "message_with_ts", ChatServerEndpoints.SUBMIT_MESSAGE, message(T_REQ));
        signedCase(fresh, "creation_legacy_no_ts", ChatServerEndpoints.CREATE_CONVERSATION, creation(null));
        signedCase(fresh, "creation_with_ts", ChatServerEndpoints.CREATE_CONVERSATION, creation(T_REQ));
        BasicMessageRequestBean original = message(T_REQ);
        ObjectNode share = fresh.addObject();
        share.put("name", "share_history_inner_original_with_ts");
        share.set("original_envelope", M.valueToTree(original));
        share.put("original_pl_canonical", SimpleRequestHelper.getCanonicalJson(
                original.getBasicMessageSignedContentBean()));
        share.set("inner_plaintext", M.valueToTree(BasicMessageEncryptedContentBean.builder()
                .textMessage("sharing history").action(MessageAction.SHARE_HISTORY).originalMessage(original)
                .clientProtocolVersion("1.2").build()));

        // ---- purged-message fingerprint (operator 2026-12-10)
        ObjectNode fp = root.putObject("purged_message_fingerprint");
        fp.put("rule", "SHA3-256 of the message_signature string (UTF-8), lowercase hex");
        fp.put("message_signature", PURGED_SIGNATURE);
        fp.put("fingerprint", ChatCryptoUtils.purgedMessageFingerprint(PURGED_SIGNATURE));

        DefaultPrettyPrinter pp = new DefaultPrettyPrinter();
        pp.indentObjectsWith(new DefaultIndenter("  ", "\n"));
        pp.indentArraysWith(new DefaultIndenter("  ", "\n"));
        return M.writer(pp).writeValueAsString(root) + "\n";
    }
}
