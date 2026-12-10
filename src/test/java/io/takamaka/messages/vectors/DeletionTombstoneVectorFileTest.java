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
        for (JsonNode c : root.get("not_refusals")) {
            assertTrue(ChatRefusal.parse(c.get("text").asText()).isEmpty(), c.get("name").asText());
        }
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
