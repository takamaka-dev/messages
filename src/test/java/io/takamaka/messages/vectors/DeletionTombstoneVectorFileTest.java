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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.takamaka.messages.chat.conversation.ConversationEventBean;
import io.takamaka.messages.chat.core.ChatRefusal;
import io.takamaka.messages.chat.core.ChatRefusalCodes;
import io.takamaka.messages.chat.core.SignedMessageBean;
import io.takamaka.messages.chat.core.TombstoneResponseBean;
import io.takamaka.messages.chat.message.BasicMessageEncryptedContentBean;
import io.takamaka.messages.chat.message.BasicMessageRequestBean;
import io.takamaka.messages.chat.user.DeregisterUserRequestBean;
import io.takamaka.messages.chat.user.KeyStatusBean;
import io.takamaka.messages.chat.user.ReactivateUserRequestBean;
import io.takamaka.messages.exception.InvalidChatMessageSignatureException;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.SimpleRequestHelper;
import io.takamaka.wallet.utils.TkmSignUtils;
import io.takamaka.wallet.utils.TkmTextUtils;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.erdtman.jcs.JsonCanonicalizer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks {@code deletion/java_deletion_tombstone_vectors.json} (DELETION_WIRE_CONTRACT v1.1 §9): the committed file
 * equals the generator's output (regenerate deliberately with {@code -Ddeletion.vectors.write=true}), and every
 * signed envelope in it verifies with {@link ChatCryptoUtils#verifySignedMessage}.
 */
class DeletionTombstoneVectorFileTest {

    static final String RESOURCE = "/deletion/java_deletion_tombstone_vectors.json";
    static final Path SOURCE = Paths.get("src/test/resources/deletion/java_deletion_tombstone_vectors.json");
    static final ObjectMapper M = new ObjectMapper();
    static String text;
    static JsonNode root;

    @BeforeAll
    static void load() throws Exception {
        if (Boolean.getBoolean("deletion.vectors.write")) {
            Files.createDirectories(SOURCE.getParent());
            Files.writeString(SOURCE, DeletionTombstoneVectorGenerator.render());
            text = Files.readString(SOURCE);
        } else {
            try (InputStream in = DeletionTombstoneVectorFileTest.class.getResourceAsStream(RESOURCE)) {
                assertNotNull(in, "missing " + RESOURCE + " — run with -Ddeletion.vectors.write=true");
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        root = M.readTree(text);
    }

    private static String jcs(JsonNode n) throws Exception {
        return new JsonCanonicalizer(M.writeValueAsString(n)).getEncodedString();
    }

    private static SignedMessageBean verify(JsonNode envelope) throws Exception {
        return ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(envelope));
    }

    private static SignedMessageBean verify(String verbatim) throws Exception {
        return ChatCryptoUtils.verifySignedMessage(verbatim);
    }

    @Test
    void committedFileEqualsTheReferenceOutput() throws Exception {
        assertEquals(DeletionTombstoneVectorGenerator.render(), text,
                "vectors drifted from the Java reference: regenerate deliberately (-Ddeletion.vectors.write=true)");
    }

    /** The common checks of one signed case (pl, its JCS, signature, envelope, its JCS, envelope hash). */
    private static SignedMessageBean checkSignedCase(JsonNode c) throws Exception {
        String name = c.get("name").asText();
        JsonNode env = c.get("envelope");
        assertEquals(c.get("signature").asText(), env.get("signature").asText(), name);
        assertEquals(c.get("message_type").asText(), env.get("message_type").asText(), name);
        assertEquals(c.get("pl_canonical").asText(), jcs(c.get("pl")), name);
        assertEquals(c.get("envelope_canonical").asText(), jcs(env), name);
        assertEquals(c.get("envelope_hash").asText(), TkmSignUtils.Hash256ToHex(c.get("envelope_canonical").asText()),
                name);
        assertTrue(c.get("envelope_hash").asText().matches("^[0-9a-f]{64}$"), name);
        SignedMessageBean bean = verify(env);
        assertEquals(c.get("envelope_hash").asText(), ChatCryptoUtils.envelopeHash(bean), name);
        assertEquals(c.get("envelope_canonical").asText(), SimpleRequestHelper.getCanonicalJson(bean), name);
        assertTrue(c.get("verifies").asBoolean(), name);
        return bean;
    }

    @Test
    void requests_sixTypes_withAndWithoutAud_verify() throws Exception {
        JsonNode requests = root.get("requests");
        assertEquals(12, requests.size());
        Set<String> types = new HashSet<>();
        for (JsonNode c : requests) {
            String name = c.get("name").asText();
            checkSignedCase(c);
            String type = c.get("message_type").asText();
            types.add(type);
            // route = the message_type lowercased without separators (contract §2.4)
            assertEquals(type.toLowerCase(Locale.ROOT).replace("_", ""), c.get("route").asText(), name);
            JsonNode pl = c.get("pl");
            assertTrue(pl.has("ts"), name + ": ts is required on the new types");
            assertEquals(type, pl.get("op").asText(), name + ": v1.3 pl.op = message_type");
            assertEquals(name.endsWith("_aud"), pl.has("aud"), name);
            boolean read = type.equals("REQUEST_KEY_STATUS") || type.equals("RETRIEVE_CONVERSATION_EVENTS");
            assertEquals(!read, pl.has("nonce"), name + ": nonce on writes only");
            pl.fields().forEachRemaining(e -> assertFalse(e.getValue().isNull(), name + ": null " + e.getKey()));
        }
        assertEquals(Set.of("DEREGISTER_USER", "REACTIVATE_USER", "REQUEST_KEY_STATUS", "LEAVE_CONVERSATION",
                "DELETE_CONVERSATION", "RETRIEVE_CONVERSATION_EVENTS"), types);
    }

    /** v1.4 (H-1): every cross_slot case gets its recorded verdict from verifyForSlot; the four contract rejects. */
    @Test
    void crossSlot_verdictsOfVerifyForSlot() throws Exception {
        Map<String, String> verdicts = new HashMap<>();
        Set<String> acceptedSlots = new HashSet<>();
        for (JsonNode c : root.get("cross_slot")) {
            String name = c.get("name").asText();
            ChatCryptoUtils.EnvelopeSlot slot = ChatCryptoUtils.EnvelopeSlot.valueOf(c.get("slot").asText());
            assertEquals(slot.messageType(), c.get("expected_message_type").asText(), name);
            String hash = c.has("expected_conversation_hash") ? c.get("expected_conversation_hash").asText() : null;
            String verdict;
            try {
                ChatCryptoUtils.verifyForSlot(c.get("envelope").asText(), slot, c.get("expected_from").asText(), hash);
                verdict = "accept";
            } catch (io.takamaka.messages.exception.ChatMessageException ex) {
                verdict = "reject";
            }
            // the string form agrees with the named-slot form
            String verdict2;
            try {
                ChatCryptoUtils.verifyForSlot(c.get("envelope").asText(), c.get("expected_message_type").asText(),
                        c.get("expected_from").asText(), hash);
                verdict2 = "accept";
            } catch (io.takamaka.messages.exception.ChatMessageException ex) {
                verdict2 = "reject";
            }
            assertEquals(c.get("expect").asText(), verdict, name);
            assertEquals(verdict, verdict2, name);
            verdicts.put(name, verdict);
            if ("accept".equals(verdict)) {
                acceptedSlots.add(slot.name());
            }
        }
        assertEquals(ChatCryptoUtils.EnvelopeSlot.values().length, acceptedSlots.size(), "an accept case per slot");
        for (String reject : new String[]{"retrieve_events_served_as_member_left",
            "request_key_status_served_as_member_deregistered", "leave_served_as_conversation_deleted",
            "delete_with_the_wrong_conversation_hash"}) {
            assertEquals("reject", verdicts.get(reject), reject);
        }
    }

    /**
     * v1.4.1 (§13 M-1): the reactivation chain D1, R1, D2, R2 served in four orders. The rule is re-implemented here,
     * independently of the generator, and every step and final state must match the file.
     */
    @Test
    void reactivationChain_fourOrders_matchTheClientRule() throws Exception {
        JsonNode rc = root.get("reactivation_chain");
        String address = rc.get("address").asText();
        Map<String, SignedMessageBean> env = new HashMap<>();
        Map<String, Long> ts = new HashMap<>();
        for (String id : new String[]{"D1", "R1", "D2", "R2"}) {
            String json = rc.get("envelopes").get(id).asText();
            ChatCryptoUtils.EnvelopeSlot slot = id.startsWith("D")
                    ? ChatCryptoUtils.EnvelopeSlot.KEY_STATUS_DEREGISTRATION
                    : ChatCryptoUtils.EnvelopeSlot.KEY_STATUS_REACTIVATION;
            SignedMessageBean b = ChatCryptoUtils.verifyForSlot(json, slot, address, null);
            env.put(id, b);
            ts.put(id, M.readTree(json).get("pl").get("ts").asLong());
        }
        assertTrue(ts.get("D1") < ts.get("R1") && ts.get("R1") < ts.get("D2") && ts.get("D2") < ts.get("R2"),
                "strictly increasing ts");
        String h1 = ChatCryptoUtils.envelopeHash(env.get("D1"));
        String h2 = ChatCryptoUtils.envelopeHash(env.get("D2"));
        assertEquals(h1, rc.get("hashes").get("D1").asText());
        assertEquals(h2, rc.get("hashes").get("D2").asText());
        assertEquals(h1, ((ReactivateUserRequestBean) env.get("R1")).getPl().getReactivates());
        assertEquals(h2, ((ReactivateUserRequestBean) env.get("R2")).getPl().getReactivates());

        Map<String, JsonNode> orders = new HashMap<>();
        for (JsonNode o : rc.get("orders")) {
            String name = o.get("name").asText();
            orders.put(name, o);
            JsonNode init = o.get("initial");
            String status = init.get("status").asText();
            String stored = init.get("stored_hash").isNull() ? null : init.get("stored_hash").asText();
            Long deregTs = init.get("deregistration_ts").isNull() ? null : init.get("deregistration_ts").asLong();
            Long reactTs = init.get("reactivation_ts").isNull() ? null : init.get("reactivation_ts").asLong();
            // contract v1.4.1 §13 M-1, re-implemented: deregistration hashes seen so far, kept reactivations
            Set<String> seen = new HashSet<>();
            if (stored != null) {
                seen.add(stored);
            }
            java.util.List<String> kept = new java.util.ArrayList<>();
            int i = 0;
            for (JsonNode id : o.get("sequence")) {
                String k = id.asText();
                long t = ts.get(k);
                boolean accepted;
                boolean pendingNow = false;
                java.util.List<String> applied = new java.util.ArrayList<>();
                if (k.startsWith("D")) {
                    String h = ChatCryptoUtils.envelopeHash(env.get(k));
                    seen.add(h);
                    accepted = !(reactTs != null && t <= reactTs) && !(deregTs != null && t <= deregTs);
                    if (accepted) {
                        stored = h;
                        deregTs = t;
                        status = "DEREGISTERED";
                    }
                    kept.sort(java.util.Comparator.comparing(ts::get));
                    for (String r : new java.util.ArrayList<>(kept)) {
                        ReactivateUserRequestBean rb = (ReactivateUserRequestBean) env.get(r);
                        if (!seen.contains(rb.getPl().getReactivates())) {
                            continue;
                        }
                        kept.remove(r);
                        if ("DEREGISTERED".equals(status) && rb.getPl().getReactivates().equals(stored)
                                && ts.get(r) > deregTs) {
                            status = "REGISTERED";
                            reactTs = ts.get(r);
                            applied.add(r);
                        }
                    }
                } else {
                    String names = ((ReactivateUserRequestBean) env.get(k)).getPl().getReactivates();
                    accepted = "DEREGISTERED".equals(status) && names.equals(stored) && t > deregTs;
                    if (accepted) {
                        status = "REGISTERED";
                        reactTs = t;
                    } else if (!seen.contains(names)) {
                        kept.add(k);
                        pendingNow = true;
                    }
                }
                JsonNode step = o.get("steps").get(i++);
                String at = name + " step " + i;
                assertEquals(k, step.get("envelope").asText(), name);
                assertEquals(accepted, step.get("accepted").asBoolean(), at);
                assertEquals(pendingNow, step.get("pending").asBoolean(), at);
                assertEquals(applied, M.convertValue(step.get("applied_pending"), java.util.List.class), at);
                assertEquals(new java.util.TreeSet<>(kept),
                        new java.util.TreeSet<>(M.convertValue(step.get("pending_reactivations"), java.util.List.class)), at);
                assertEquals(status, step.get("status").asText(), at);
                assertEquals(stored, step.get("stored_hash").isNull() ? null : step.get("stored_hash").asText(), at);
            }
            assertEquals(status, o.get("final").get("status").asText(), name);
            assertEquals(stored, o.get("final").get("stored_hash").asText(), name);
            assertEquals(0, o.get("final").get("pending_reactivations").size(), name + ": nothing left pending");
        }
        assertEquals(Set.of("in_order", "r2_before_d2", "d1_replayed_after_r2", "only_d2_r2_to_a_client_that_saw_d1"),
                orders.keySet());
        assertEquals("REGISTERED", orders.get("in_order").get("final").get("status").asText());
        assertEquals(h2, orders.get("in_order").get("final").get("stored_hash").asText());
        // v1.4.1 M-1: R2 names a deregistration not seen yet: KEPT, then applied when D2 arrives
        JsonNode early = orders.get("r2_before_d2");
        assertTrue(early.get("steps").get(2).get("pending").asBoolean(), "R2 kept");
        assertEquals("R2", early.get("steps").get(3).get("applied_pending").get(0).asText(), "R2 applied with D2");
        assertEquals("REGISTERED", early.get("final").get("status").asText());
        assertEquals(h2, early.get("final").get("stored_hash").asText());
        assertFalse(orders.get("d1_replayed_after_r2").get("steps").get(4).get("accepted").asBoolean(),
                "a replayed old deregistration is ignored");
        assertEquals("REGISTERED", orders.get("d1_replayed_after_r2").get("final").get("status").asText());
        assertEquals("REGISTERED",
                orders.get("only_d2_r2_to_a_client_that_saw_d1").get("final").get("status").asText());
    }

    /** v1.4 (Q-5): every reactivation in the file carries its own registration, same signer, same nonce. */
    @Test
    void reactivations_carryTheirRegistration() throws Exception {
        int n = 0;
        for (JsonNode c : root.get("requests")) {
            if (!"REACTIVATE_USER".equals(c.get("message_type").asText())) {
                continue;
            }
            JsonNode reg = c.get("pl").get("registration");
            assertNotNull(reg, c.get("name").asText());
            assertEquals(c.get("envelope").get("from").asText(), reg.get("from").asText());
            assertEquals("REGISTER_USER_SIGNED_REQUEST", reg.get("message_type").asText());
            assertEquals(c.get("pl").get("nonce").get("nonce").asText(),
                    reg.get("register_user_request_signed_content").get("nonce").get("nonce").asText());
            ChatCryptoUtils.verifySignedMessage(M.writeValueAsString(reg));
            n++;
        }
        assertEquals(2, n);
    }

    /** v1.4 (Iris §7.299 M-1): one unsigned extra key, at the top level or inside pl, is rejected (strict beans). */
    @Test
    void extraKeyEnvelopes_areRejected() throws Exception {
        JsonNode cases = root.get("extra_key");
        assertEquals(2, cases.size());
        Set<String> where = new HashSet<>();
        for (JsonNode c : cases) {
            String name = c.get("name").asText();
            assertEquals("reject", c.get("expect").asText(), name);
            JsonNode env = c.get("envelope");
            String key = c.get("extra_key").asText();
            boolean inPl = "pl".equals(c.get("where").asText());
            assertTrue((inPl ? env.get("pl") : env).has(key), name);
            assertThrows(InvalidChatMessageSignatureException.class, () -> verify(env), name);
            // without the extra key the same envelope verifies: only the key is refused
            ObjectNode clean = env.deepCopy();
            ((ObjectNode) (inPl ? clean.get("pl") : clean)).remove(key);
            verify(clean);
            where.add(c.get("where").asText());
        }
        assertEquals(Set.of("envelope", "pl"), where);
    }

    /**
     * Iris's request (§7.299): every ChatRefusal built from the vectors' refusal cases goes through the §6.2 wording
     * guard, field by field and as the full ERROR-frame text.
     */
    @Test
    void everyVectorRefusal_passesTheWordingGuard() throws Exception {
        int n = 0;
        for (JsonNode c : root.get("refusals")) {
            String name = c.get("name").asText();
            ChatRefusal r = M.treeToValue(c.get("parsed"), ChatRefusal.class);
            java.util.List<String> texts = new java.util.ArrayList<>();
            texts.add(r.format());
            texts.add(r.getCode());
            texts.add(r.getKey());
            texts.add(r.getReason());
            texts.add(r.getDeregistrationHash());
            texts.add(r.getEnvelope());
            if (r.getMembers() != null) {
                texts.addAll(r.getMembers());
            }
            if (r.getReasons() != null) {
                texts.addAll(r.getReasons());
            }
            for (String t : texts) {
                assertFalse(ChatRefusalCodes.violatesWording(t), name + ": " + t);
            }
            n++;
        }
        assertEquals(ChatRefusalCodes.all().size() + 1, n);
    }

    /** v1.3 §2.2: a genuine envelope relabelled as another type is rejected (a leave sent as a delete included). */
    @Test
    void relabelledEnvelopes_areRejected() throws Exception {
        JsonNode relabelled = root.get("relabelled");
        assertEquals(2, relabelled.size());
        Set<String> pairs = new HashSet<>();
        for (JsonNode c : relabelled) {
            String name = c.get("name").asText();
            assertEquals("reject", c.get("expect").asText(), name);
            JsonNode env = c.get("envelope");
            assertEquals(c.get("relabelled_as").asText(), env.get("message_type").asText(), name);
            assertEquals(c.get("signed_as").asText(), env.get("pl").get("op").asText(), name);
            assertThrows(InvalidChatMessageSignatureException.class, () -> verify(env), name);
            // the same envelope with its true label verifies: the signature itself is genuine
            ObjectNode back = env.deepCopy();
            back.put("message_type", c.get("signed_as").asText());
            verify(back);
            pairs.add(c.get("signed_as").asText() + "->" + c.get("relabelled_as").asText());
        }
        assertTrue(pairs.contains("LEAVE_CONVERSATION->DELETE_CONVERSATION"), "a leave sent as DELETE_CONVERSATION");
        assertTrue(pairs.contains("DELETE_CONVERSATION->LEAVE_CONVERSATION"));
    }

    @Test
    void hashChain_reactivationNamesTheLatestDeregistration() throws Exception {
        JsonNode chain = root.get("hash_chain");
        Map<String, JsonNode> steps = new HashMap<>();
        for (JsonNode s : chain.get("steps")) {
            checkSignedCase(s);
            steps.put(s.get("name").asText(), s);
        }
        String h1 = steps.get("1_deregistration").get("envelope_hash").asText();
        String h3 = steps.get("3_deregistration_again").get("envelope_hash").asText();
        assertEquals(h1, chain.get("deregistration_hash_1").asText());
        assertEquals(h3, chain.get("deregistration_hash_3").asText());
        // the server's verdict: reactivates must equal the CURRENT (latest) hash
        String current = h1;
        for (String name : new String[]{"1_deregistration", "2_reactivation_names_1", "3_deregistration_again",
            "4_reactivation_names_stale_1", "5_reactivation_names_latest_3"}) {
            JsonNode s = steps.get(name);
            if ("DEREGISTER_USER".equals(s.get("message_type").asText())) {
                current = s.get("envelope_hash").asText();
                continue;
            }
            String verdict = current.equals(s.get("pl").get("reactivates").asText())
                    ? "OK" : ChatRefusalCodes.REACTIVATION_MISMATCH;
            assertEquals(s.get("expected").asText(), verdict, name);
            assertTrue(s.get("pl").get("reactivate").asBoolean(), name);
        }
        // the client rule: the reactivation's ts is after the deregistration's ts
        assertTrue(steps.get("2_reactivation_names_1").get("pl").get("ts").asLong()
                > steps.get("1_deregistration").get("pl").get("ts").asLong());
        assertTrue(steps.get("5_reactivation_names_latest_3").get("pl").get("ts").asLong()
                > steps.get("3_deregistration_again").get("pl").get("ts").asLong());
    }

    @Test
    void keyStatus_eachState_andItsEnvelopesVerify() throws Exception {
        Set<String> states = new HashSet<>();
        for (JsonNode c : root.get("key_status")) {
            String name = c.get("name").asText();
            KeyStatusBean k = M.readValue(c.get("json").asText(), KeyStatusBean.class);
            assertEquals(c.get("json").asText(), M.writeValueAsString(k), name);
            assertEquals(c.get("bean"), M.valueToTree(k), name);
            states.add(k.getState());
            assertEquals(ChatRefusalCodes.KeyStatus.UNKNOWN.equals(k.getState()), k.getSince() == null, name);
            if (k.getRegistration() != null) {
                assertEquals(k.getAddress(), verify(k.getRegistration()).getFrom(), name);
            }
            if (k.getDeregistration() != null) {
                SignedMessageBean d = verify(k.getDeregistration());
                assertInstanceOf(DeregisterUserRequestBean.class, d, name);
                assertEquals(k.getAddress(), d.getFrom(), name);
                assertEquals(k.getDeregistrationHash(), ChatCryptoUtils.envelopeHash(d), name);
                // whitespace-proof: the same hash from the verbatim string's own JCS form
                assertEquals(k.getDeregistrationHash(), TkmSignUtils.Hash256ToHex(
                        new JsonCanonicalizer(k.getDeregistration()).getEncodedString()), name);
            }
            if (k.getReactivation() != null) {
                ReactivateUserRequestBean r = (ReactivateUserRequestBean) verify(k.getReactivation());
                assertEquals(k.getDeregistrationHash(), r.getPl().getReactivates(), name + ": R-A pair");
            }
        }
        assertEquals(new HashSet<>(ChatRefusalCodes.KeyStatus.ALL), states);
    }

    @Test
    void conversationEvents_eachType_verifyUnderTheMember() throws Exception {
        Set<String> types = new HashSet<>();
        for (JsonNode c : root.get("conversation_events")) {
            String name = c.get("name").asText();
            ConversationEventBean e = M.readValue(c.get("json").asText(), ConversationEventBean.class);
            assertEquals(c.get("json").asText(), M.writeValueAsString(e), name);
            types.add(e.getEventType());
            SignedMessageBean env = verify(e.getSignedEnvelope());
            assertEquals(e.getMember(), env.getFrom(), name);
            JsonNode pl = M.readTree(e.getSignedEnvelope()).get("pl");
            switch (e.getEventType()) {
                case ChatRefusalCodes.EventType.MEMBER_LEFT -> {
                    assertEquals("LEAVE_CONVERSATION", env.getMessageType(), name);
                    assertEquals(e.getConversationHashName(), pl.get("conversation_hash_name").asText(), name);
                }
                case ChatRefusalCodes.EventType.MEMBER_DEREGISTERED -> {
                    assertEquals("DEREGISTER_USER", env.getMessageType(), name);
                    assertFalse(pl.has("conversation_hash_name"), name);
                }
                case ChatRefusalCodes.EventType.MEMBER_REACTIVATED ->
                    assertEquals("REACTIVATE_USER", env.getMessageType(), name);
                default ->
                    throw new AssertionError(name);
            }
        }
        assertEquals(new HashSet<>(ChatRefusalCodes.EventType.ALL), types);
    }

    @Test
    void tombstoneResponses_roundTrip() throws Exception {
        int ok = 0;
        int ko = 0;
        for (JsonNode c : root.get("tombstone_responses")) {
            String name = c.get("name").asText();
            TombstoneResponseBean b = M.readValue(c.get("json").asText(), TombstoneResponseBean.class);
            assertEquals(c.get("json").asText(), M.writeValueAsString(b), name);
            assertNotNull(b.getServerTime(), name);
            if (b.isSuccess()) {
                ok++;
                assertTrue(b.getEnvelopeHash().matches("^[0-9a-f]{64}$"), name);
                assertEquals(null, b.getErrorCode(), name);
            } else {
                ko++;
                assertEquals(b.getErrorCode(), b.getRefusal().getCode(), name);
                assertEquals(ChatRefusalCodes.keyOf(b.getErrorCode()), b.getRefusal().getKey(), name);
            }
        }
        assertTrue(ok >= 1 && ko >= 1);
    }

    @Test
    void refusals_everyCode_parseAndFormat_andObeyTheWordingRule() throws Exception {
        Set<String> codes = new HashSet<>();
        for (JsonNode c : root.get("refusals")) {
            String name = c.get("name").asText();
            String t = c.get("text").asText();
            assertTrue(t.startsWith(ChatRefusal.PREFIX), name);
            ChatRefusal r = ChatRefusal.parse(t).orElseThrow(() -> new AssertionError(name));
            assertEquals(c.get("parsed"), M.valueToTree(r), name);
            assertEquals(t, r.format(), name);
            assertEquals(c.get("code").asText(), r.getCode(), name);
            assertTrue(ChatRefusal.CODE_PATTERN.matcher(r.getCode()).matches(), name);
            assertEquals('{', t.charAt(ChatRefusal.PREFIX.length()), name);
            assertEquals(ChatRefusalCodes.keyOf(r.getCode()), r.getKey(), name);
            assertNotNull(r.getServerTime(), name);
            assertFalse(ChatRefusalCodes.violatesWording(t), name + ": " + t);
            codes.add(r.getCode());
            if (r.getEnvelope() != null) {
                assertEquals("DELETE_CONVERSATION", verify(r.getEnvelope()).getMessageType(), name);
            }
        }
        assertEquals(new HashSet<>(ChatRefusalCodes.all()), codes);
        assertTrue(codes.contains(ChatRefusalCodes.MESSAGE_PURGED));
        Set<String> notRefusals = new HashSet<>();
        for (JsonNode c : root.get("not_refusals")) {
            assertTrue(ChatRefusal.parse(c.get("text").asText()).isEmpty(), c.get("name").asText());
            notRefusals.add(c.get("name").asText());
        }
        // Iris §7.301 L-8 / M-3
        assertTrue(notRefusals.containsAll(Set.of("space_after_colon", "padded_code", "lowercase_code",
                "trailing_newline", "trailing_space")));
    }

    @Test
    void freshness_legacyCanonicalUnchanged_tsUnderstood() throws Exception {
        Map<String, JsonNode> cases = new HashMap<>();
        for (JsonNode c : root.get("freshness")) {
            cases.put(c.get("name").asText(), c);
        }
        JsonNode legacy = cases.get("message_legacy_no_ts");
        checkSignedCase(legacy);
        assertEquals(legacy.get("pl_canonical_1_16").asText(), legacy.get("pl_canonical").asText(),
                "the 1.16 canonical form of a message without ts must not move");
        assertTrue(legacy.get("pl_canonical").asText().contains("\"cited_users\":null"));
        assertFalse(legacy.get("pl").has("ts"));

        JsonNode withTs = cases.get("message_with_ts");
        checkSignedCase(withTs);
        assertTrue(withTs.get("pl_canonical").asText().contains("\"ts\":"));
        assertTrue(withTs.get("pl_canonical").asText().contains("\"cited_users\":null"));

        assertFalse(checkSignedCaseTopic(cases.get("creation_legacy_no_ts")).has("ts"));
        assertTrue(checkSignedCaseTopic(cases.get("creation_with_ts")).has("ts"));

        JsonNode share = cases.get("share_history_inner_original_with_ts");
        BasicMessageRequestBean original = (BasicMessageRequestBean) verify(share.get("original_envelope"));
        assertNotNull(original.getBasicMessageSignedContentBean().getTs());
        assertEquals(share.get("original_pl_canonical").asText(),
                SimpleRequestHelper.getCanonicalJson(original.getBasicMessageSignedContentBean()));
        BasicMessageEncryptedContentBean inner = TkmTextUtils.getJacksonMapper().treeToValue(
                share.get("inner_plaintext"), BasicMessageEncryptedContentBean.class);
        assertEquals("share_history", inner.getAction());
        assertEquals(original, inner.getOriginalMessage());
        assertInstanceOf(BasicMessageRequestBean.class, ChatCryptoUtils.verifySignedMessage(
                M.writeValueAsString(inner.getOriginalMessage())));
    }

    private static JsonNode checkSignedCaseTopic(JsonNode c) throws Exception {
        checkSignedCase(c);
        return c.get("pl");
    }

    /**
     * Hard rule: the cross-platform message fixtures signed by 1.16 still canonicalise byte-identically under the
     * 1.17 bean (which knows {@code ts}): JCS of the raw signed node == JCS of the re-serialised bean, and they verify.
     */
    @Test
    void crossPlatformFixtures_canonicalUnchangedUnder117() throws Exception {
        File dir = new File("src/test/resources/cross-platform-vectors/fixtures");
        File[] fixtures = dir.listFiles((d, n) -> n.startsWith("V"));
        assertNotNull(fixtures);
        assertTrue(fixtures.length >= 19);
        for (File f : fixtures) {
            JsonNode wire = M.readTree(new File(f, "wire_format.json"));
            JsonNode signedNode = wire.get("basic_message_signed_content_bean");
            BasicMessageRequestBean bean = (BasicMessageRequestBean) verify(wire);
            assertEquals(jcs(signedNode), SimpleRequestHelper.getCanonicalJson(bean.getBasicMessageSignedContentBean()),
                    f.getName());
            assertFalse(signedNode.has("ts"), f.getName());
        }
    }

    @Test
    void purgedMessageFingerprint_isSha3OfTheSignature() throws Exception {
        JsonNode fp = root.get("purged_message_fingerprint");
        String sig = fp.get("message_signature").asText();
        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA3-256").digest(sig.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, fp.get("fingerprint").asText());
        assertEquals(expected, ChatCryptoUtils.purgedMessageFingerprint(sig));
    }
}
