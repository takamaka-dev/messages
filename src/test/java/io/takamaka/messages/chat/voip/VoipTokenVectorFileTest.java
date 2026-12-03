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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.takamaka.messages.chat.core.ServerInfoResponseBean;
import io.takamaka.messages.utils.ChatSignatureVerifier;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The committed {@code java_voip_token_vectors.json} (DR-074 §11) is the Java reference output, and every case in it
 * has the verdict the DR asks for. A port (rsclient-flutter) reads the SAME file.
 *
 * <p>To regenerate deliberately: {@code mvn -o test -Dtest=VoipTokenVectorFileTest -Dvoip.vectors.write=true}.</p>
 */
class VoipTokenVectorFileTest {

    static final String RESOURCE = "/voip/java_voip_token_vectors.json";
    static final Path SOURCE = Paths.get("src/test/resources/voip/java_voip_token_vectors.json");
    static final ObjectMapper M = new ObjectMapper();
    static String text;
    static JsonNode root;

    /**
     * DR-074 amendment 2: the seven-member file is FROZEN (the Dart port copies it byte for byte). Its SHA-256 at
     * Messages d8ddd8d; a change here means the amendment broke the seven-member canonical form.
     */
    static final String FROZEN_SHA256 = "be191823036475855973aae3100ab9f85c46f58cf2489a2b81bfe1fd12c310fb";

    static final String PUSH_RESOURCE = "/voip/java_voip_push_key_vectors.json";
    static final Path PUSH_SOURCE = Paths.get("src/test/resources/voip/java_voip_push_key_vectors.json");
    static String pushText;
    static JsonNode pushRoot;

    @BeforeAll
    static void load() throws Exception {
        if (Boolean.getBoolean("voip.vectors.write")) {
            Files.createDirectories(SOURCE.getParent());
            Files.writeString(SOURCE, VoipTokenVectorGenerator.render());
            text = Files.readString(SOURCE);
        } else {
            try (InputStream in = VoipTokenVectorFileTest.class.getResourceAsStream(RESOURCE)) {
                assertNotNull(in, "missing " + RESOURCE + " — run with -Dvoip.vectors.write=true");
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        root = M.readTree(text);
        if (Boolean.getBoolean("voip.push.key.vectors.write")) {
            Files.createDirectories(PUSH_SOURCE.getParent());
            Files.writeString(PUSH_SOURCE, VoipTokenVectorGenerator.renderPushKey());
            pushText = Files.readString(PUSH_SOURCE);
        } else {
            try (InputStream in = VoipTokenVectorFileTest.class.getResourceAsStream(PUSH_RESOURCE)) {
                assertNotNull(in, "missing " + PUSH_RESOURCE + " — run with -Dvoip.push.key.vectors.write=true");
                pushText = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        pushRoot = M.readTree(pushText);
    }

    private static String sha256(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    private static Map<String, JsonNode> pushByName(String array) {
        Map<String, JsonNode> m = new HashMap<>();
        for (JsonNode c : pushRoot.get(array)) {
            assertNull(m.put(c.get("name").asText(), c), "duplicate case name");
        }
        return m;
    }

    @Test
    void sevenMemberFile_isFrozen_byteForByte() throws Exception {
        assertEquals(FROZEN_SHA256, sha256(text), "the committed seven-member file changed");
        assertEquals(FROZEN_SHA256, sha256(VoipTokenVectorGenerator.render()),
                "the generator no longer reproduces the frozen seven-member file");
    }

    @Test
    void pushKeyFile_equalsTheReferenceOutput() throws Exception {
        assertEquals(VoipTokenVectorGenerator.renderPushKey(), pushText,
                "push-key vectors drifted from the Java reference: regenerate deliberately "
                + "(-Dvoip.push.key.vectors.write=true)");
        assertTrue(StandardCharsets.US_ASCII.newEncoder().canEncode(pushText), "the vector file is ASCII");
        assertFalse(pushText.contains("\r"), "LF only");
    }

    @Test
    void pushKeyFile_reusesTheFcmPushKey_andTheSameSigner() throws Exception {
        JsonNode fcm;
        try (InputStream in = VoipTokenVectorFileTest.class.getResourceAsStream("/java_fcm_push_key_vectors.json")) {
            assertNotNull(in);
            fcm = M.readTree(in);
        }
        JsonNode p1 = null;
        for (JsonNode r : fcm.get("vectors")) {
            if ("P1".equals(r.get("id").asText())) {
                p1 = r;
            }
        }
        assertNotNull(p1);
        JsonNode in = pushRoot.get("push_key_input");
        assertEquals(p1.get("push_key").asText(), in.get("push_key").asText());
        assertEquals(p1.get("push_key_id").asText(), in.get("push_key_id").asText());
        assertEquals(root.get("signer_identity"), pushRoot.get("signer_identity"));
        assertEquals(root.get("nonce"), pushRoot.get("nonce"));
        JsonNode k = pushRoot.get("constants");
        assertEquals("push_key", k.get("push_key_key").asText());
        assertEquals("push_seal", k.get("push_seal_key").asText());
        assertEquals("push_key_id", k.get("push_key_id_key").asText());
        assertEquals("voipPushSealSuites", k.get("serverinfo_key").asText());
        assertEquals("tkm-push/v1", k.get("suite").asText());
        assertEquals("INVALID_PUSH_KEY", k.get("invalid_push_key").asText());
    }

    @Test
    void pushKeyAcceptedVectors_verify_passTheCheck_andEchoTheKid() throws Exception {
        Map<String, JsonNode> ok = pushByName("accepted_vectors");
        assertEquals(java.util.Set.of("register_sandbox_sealed", "register_production_sealed", "register_token_200_sealed"),
                ok.keySet());
        Map<String, JsonNode> seven = byName("positive_vectors");
        String signer = pushRoot.get("signer_identity").get("signer_public_key").asText();
        String kid = pushRoot.get("push_key_input").get("push_key_id").asText();
        for (JsonNode c : ok.values()) {
            String name = c.get("name").asText();
            assertEquals("OK", c.get("expected").asText(), name);
            assertEquals("OK", c.get("push_key_check").asText(), name);
            assertEquals("OK", VoipTokenVectorGenerator.verdict(c.get("envelope_json"), VoipTokenRules.OP_REGISTER,
                    "rschat:rig1"), name);
            String canon = c.get("signed_canonical_jcs").asText();
            assertTrue(ChatSignatureVerifier.verifyEd25519(signer, c.get("signature_b64url").asText(), canon).isValid(), name);
            assertEquals(kid, c.get("push_key_id").asText(), name);
            assertTrue(canon.contains(",\"push_key\":\"" + pushRoot.get("push_key_input").get("push_key").asText()
                    + "\",\"push_seal\":\"tkm-push/v1\",\"tp\":\""), name + ": " + canon);
            // the same content without the pair IS the frozen seven-member canonical form
            JsonNode twin = seven.get(name.replace("_sealed", ""));
            assertNotNull(twin, name);
            ObjectNode content = ((ObjectNode) c.get("envelope_json").get("voip_token_signed_content")).deepCopy();
            content.remove("push_key");
            content.remove("push_seal");
            assertEquals(twin.get("signed_canonical_jcs").asText(),
                    new org.erdtman.jcs.JsonCanonicalizer(M.writeValueAsString(content)).getEncodedString(), name);
            assertEquals(twin.get("token_hash").asText(), c.get("token_hash").asText(), name);
        }
    }

    @Test
    void pushKeyRefusalVectors_haveTheVerdictOfTheDesign() throws Exception {
        Map<String, JsonNode> ref = pushByName("refusal_vectors");
        Map<String, String[]> want = new HashMap<>();   // {code, push_key_check}
        want.put("only_push_key", new String[]{"INVALID_PUSH_KEY", "OK"});
        want.put("only_push_seal", new String[]{"INVALID_PUSH_KEY", "ABSENT"});
        want.put("wrong_suite", new String[]{"INVALID_PUSH_KEY", "OK"});
        want.put("suite_case_differs", new String[]{"INVALID_PUSH_KEY", "OK"});
        want.put("bad_encoding_std_base64", new String[]{"INVALID_PUSH_KEY", "BAD_ENCODING"});
        want.put("bad_encoding_missing_padding", new String[]{"INVALID_PUSH_KEY", "BAD_ENCODING"});
        want.put("wrong_length_31", new String[]{"INVALID_PUSH_KEY", "BAD_KEY_LENGTH"});
        want.put("wrong_length_33", new String[]{"INVALID_PUSH_KEY", "BAD_KEY_LENGTH"});
        want.put("high_bit_set", new String[]{"INVALID_PUSH_KEY", "HIGH_BIT"});
        want.put("non_canonical_p_plus_9", new String[]{"INVALID_PUSH_KEY", "NON_CANONICAL"});
        want.put("non_canonical_p", new String[]{"INVALID_PUSH_KEY", "NON_CANONICAL"});
        want.put("low_order_u0", new String[]{"INVALID_PUSH_KEY", "LOW_ORDER"});
        want.put("low_order_order8", new String[]{"INVALID_PUSH_KEY", "LOW_ORDER"});
        want.put("pair_on_unregister", new String[]{"VALIDATION_ERROR", "OK"});
        want.put("order_seven_first", new String[]{"VALIDATION_ERROR", "LOW_ORDER"});
        want.put("order_aud_first", new String[]{"AUD_MISMATCH", "OK"});
        want.put("order_one_of_pair_before_unregister", new String[]{"INVALID_PUSH_KEY", "OK"});
        want.put("order_unregister_before_suite", new String[]{"VALIDATION_ERROR", "OK"});
        want.put("order_suite_before_key", new String[]{"INVALID_PUSH_KEY", "LOW_ORDER"});
        assertEquals(want.keySet(), ref.keySet());
        String signer = pushRoot.get("signer_identity").get("signer_public_key").asText();
        for (JsonNode c : ref.values()) {
            String name = c.get("name").asText();
            assertEquals(want.get(name)[0], c.get("expected").asText(), name);
            assertEquals(want.get(name)[1], c.get("push_key_check").asText(), name);
            assertEquals(want.get(name)[0], VoipTokenVectorGenerator.verdict(c.get("envelope_json"), routeOp(c),
                    "rschat:rig1"), name);
            assertEquals("content_check", c.get("refused_at").asText(), name);
            assertFalse(c.get("nonce_consumed").asBoolean(), name);
            assertFalse(c.has("push_key_id"), name);
            // a valid signature over the recorded canonical form: the refusal is the server's rule
            assertTrue(ChatSignatureVerifier.verifyEd25519(signer, c.get("signature_b64url").asText(),
                    c.get("signed_canonical_jcs").asText()).isValid(), name);
        }
        // one of the pair: the absent member is ABSENT from the signed bytes, never "null"
        assertFalse(ref.get("only_push_key").get("signed_canonical_jcs").asText().contains("push_seal"));
        assertFalse(ref.get("only_push_seal").get("signed_canonical_jcs").asText().contains("push_key"));
    }

    @Test
    void pushKeyOldServerVectors_areSignatureErrors() throws Exception {
        Map<String, JsonNode> old = pushByName("old_server_vectors");
        Map<String, JsonNode> ok = pushByName("accepted_vectors");
        Map<String, JsonNode> seven = byName("positive_vectors");
        assertEquals(ok.size(), old.size());
        for (JsonNode o : old.values()) {
            assertEquals(VoipTokenRules.SIGNATURE_ERROR, o.get("expected").asText());
            String of = o.get("of_accepted_vector").asText();
            assertTrue(ok.containsKey(of));
            // what the older server re-derives is exactly the seven-member form, which the client did not sign
            assertEquals(seven.get(of.replace("_sealed", "")).get("signed_canonical_jcs").asText(),
                    o.get("rederived_canonical_jcs").asText(), of);
        }
    }

    @Test
    void pushKeyResponseAndServerInfoVectors() throws Exception {
        JsonNode resp = pushRoot.get("response_vectors");
        String kid = pushRoot.get("push_key_input").get("push_key_id").asText();
        assertEquals("{\"success\":true,\"message\":\"registered\",\"error_code\":null,\"registration_time\":1700000000123,"
                + "\"push_key_id\":\"" + kid + "\"}", resp.get("stored_json").asText());
        assertEquals("{\"success\":true,\"message\":\"registered\",\"error_code\":null,\"registration_time\":1700000000123}",
                resp.get("not_stored_json").asText());
        JsonNode si = pushRoot.get("serverinfo_vectors");
        assertEquals(java.util.List.of("tkm-push/v1"),
                M.treeToValue(si.get("fcm_and_voip"), ServerInfoResponseBean.class).getVoipPushSealSuites());
        for (String absent : new String[]{"fcm_only", "neither", "voip_empty_list"}) {
            assertFalse(si.get(absent).has("voipPushSealSuites"), absent);
            assertNull(M.treeToValue(si.get(absent), ServerInfoResponseBean.class).getVoipPushSealSuites(), absent);
        }
        assertTrue(si.get("fcm_only").has("pushSealSuites"), "today's TEST/PROD shape lists the FCM suite only");
    }

    private static Map<String, JsonNode> byName(String array) {
        Map<String, JsonNode> m = new HashMap<>();
        for (JsonNode c : root.get(array)) {
            assertNull(m.put(c.get("name").asText(), c), "duplicate case name");
        }
        return m;
    }

    private static String routeOp(JsonNode c) {
        return "registervoiptoken".equals(c.get("route").asText()) ? VoipTokenRules.OP_REGISTER : VoipTokenRules.OP_UNREGISTER;
    }

    @Test
    void committedFileEqualsTheReferenceOutput() throws Exception {
        assertEquals(VoipTokenVectorGenerator.render(), text,
                "vectors drifted from the Java reference: regenerate deliberately (-Dvoip.vectors.write=true)");
        assertTrue(StandardCharsets.US_ASCII.newEncoder().canEncode(text), "the vector file is ASCII");
    }

    @Test
    void theWireNamesArePinned() {
        JsonNode k = root.get("voip_token_constants");
        assertEquals("registervoiptoken", k.get("endpoint_register").asText());
        assertEquals("unregistervoiptoken", k.get("endpoint_unregister").asText());
        assertEquals("VOIP_TOKEN_REGISTRATION", k.get("message_type").asText());
        assertEquals("voip_token_signed_content", k.get("content_key").asText());
        assertEquals("tkm-voip-token-v1", k.get("token_hash_domain").asText());
        assertEquals("USER_NOT_REGISTERED", VoipTokenRules.USER_NOT_REGISTERED);
    }

    @Test
    void positiveVectors_verifyAndPassTheCheck() throws Exception {
        Map<String, JsonNode> pos = byName("positive_vectors");
        assertEquals(5, pos.size());
        String signer = root.get("signer_identity").get("signer_public_key").asText();
        for (JsonNode c : pos.values()) {
            String name = c.get("name").asText();
            assertEquals("OK", c.get("expected").asText(), name);
            assertEquals("OK", VoipTokenVectorGenerator.verdict(c.get("envelope_json"), routeOp(c), "rschat:rig1"), name);
            // the canonical string is exactly what the signature covers, and its bytes are its UTF-8
            String canon = c.get("signed_canonical_jcs").asText();
            assertEquals(HexFormat.of().formatHex(canon.getBytes(StandardCharsets.UTF_8)),
                    c.get("signed_canonical_utf8_hex").asText(), name);
            assertTrue(ChatSignatureVerifier.verifyEd25519(signer, c.get("signature_b64url").asText(), canon).isValid(), name);
            // seven keys, sorted, the nested nonce sorted too
            assertTrue(canon.startsWith("{\"aud\":\"rschat:rig1\",\"did\":\""), name + ": " + canon);
            assertTrue(canon.contains(",\"nonce\":{\"liveness\":60000,\"nonce\":\"11111111-2222-3333-4444-555555555555\","
                    + "\"timestamp\":1700000000000},\"op\":\""), name + ": " + canon);
            // a server with another audience refuses the same envelope
            assertEquals(VoipTokenRules.AUD_MISMATCH,
                    VoipTokenVectorGenerator.verdict(c.get("envelope_json"), routeOp(c), "rschat:rig2"), name);
        }
        assertEquals(200, pos.get("register_token_200").get("envelope_json").get("voip_token_signed_content")
                .get("vt").asText().length());
    }

    @Test
    void negativeVectors_haveTheVerdictOfTheDesign() throws Exception {
        Map<String, JsonNode> neg = byName("negative_vectors");
        Map<String, String> want = new HashMap<>();
        want.put("vt_uppercase_hex", VoipTokenRules.VALIDATION_ERROR);
        want.put("vt_odd_length", VoipTokenRules.VALIDATION_ERROR);
        want.put("vt_too_short", VoipTokenRules.VALIDATION_ERROR);
        want.put("op_not_the_routes", VoipTokenRules.OP_MISMATCH);
        want.put("op_not_the_routes_reverse", VoipTokenRules.OP_MISMATCH);
        want.put("op_unknown", VoipTokenRules.OP_MISMATCH);
        want.put("env_unknown", VoipTokenRules.VALIDATION_ERROR);
        want.put("tp_forbidden_character", VoipTokenRules.VALIDATION_ERROR);
        want.put("did_too_short", VoipTokenRules.VALIDATION_ERROR);
        want.put("aud_wrong", VoipTokenRules.AUD_MISMATCH);
        // Iris S-5: null verifies and is refused by the field check; absent fails the signature
        want.put("did_null", VoipTokenRules.VOIP_FIELD_MISSING);
        want.put("did_absent", VoipTokenRules.SIGNATURE_ERROR);
        want.put("extra_key_signed", VoipTokenRules.SIGNATURE_ERROR);
        want.put("extra_key_unsigned", VoipTokenRules.VALIDATION_ERROR);
        want.put("content_changed_after_signing", VoipTokenRules.SIGNATURE_ERROR);
        want.put("voip_content_under_fcm_type", VoipTokenRules.SIGNATURE_ERROR);
        want.put("fcm_content_under_voip_type", VoipTokenRules.SIGNATURE_ERROR);
        assertEquals(want.keySet(), neg.keySet());
        String signer = root.get("signer_identity").get("signer_public_key").asText();
        for (JsonNode c : neg.values()) {
            String name = c.get("name").asText();
            assertEquals(want.get(name), c.get("expected").asText(), name);
            assertEquals(want.get(name), VoipTokenVectorGenerator.verdict(c.get("envelope_json"), routeOp(c), "rschat:rig1"), name);
            assertFalse(c.get("nonce_consumed").asBoolean(), name);
            assertEquals(VoipTokenRules.SIGNATURE_ERROR.equals(want.get(name)) ? "signature" : "content_check",
                    c.get("refused_at").asText(), name);
            // every negative envelope carries a signature that IS valid over the recorded canonical form: the
            // refusal is the server's rule, never a broken fixture
            assertTrue(ChatSignatureVerifier.verifyEd25519(signer, c.get("signature_b64url").asText(),
                    c.get("signed_canonical_jcs").asText()).isValid(), name);
        }
        assertTrue(neg.get("did_null").get("signed_canonical_jcs").asText().contains("\"did\":null"));
        assertFalse(neg.get("did_absent").get("signed_canonical_jcs").asText().contains("\"did\""));
        assertFalse(neg.get("did_absent").get("envelope_json").get("voip_token_signed_content").has("did"));
    }

    @Test
    void crossTypeVectors_theFcmCaseRefusesAVoipEnvelope() throws Exception {
        Map<String, JsonNode> x = byName("cross_type_vectors");
        assertEquals(2, x.size());
        for (JsonNode c : x.values()) {
            assertEquals(VoipTokenRules.SIGNATURE_ERROR, c.get("expected").asText(), c.get("name").asText());
            assertEquals(VoipTokenRules.SIGNATURE_ERROR, VoipTokenVectorGenerator.fcmVerdict(c.get("envelope_json")));
        }
    }

    @Test
    void serverRefusalVectors_nameAnExistingEnvelope_andASingleCode() {
        Map<String, JsonNode> pos = byName("positive_vectors");
        Map<String, JsonNode> srv = byName("server_refusal_vectors");
        assertEquals(java.util.Set.of("apns_off", "apns_off_unregister_still_works", "topic_not_on_the_allow_list",
                "env_not_accepted_by_this_server", "env_without_a_key_for_the_topics_team", "from_not_registered",
                "nonce_unknown_or_spent"), srv.keySet());
        for (JsonNode c : srv.values()) {
            assertTrue(pos.containsKey(c.get("envelope_of_positive_vector").asText()), c.get("name").asText());
            assertEquals("rschat:rig1", c.get("server").get("audience").asText());
            // the nonce is spent only by the one case that reaches the action
            assertEquals("OK".equals(c.get("expected").asText()), c.get("nonce_consumed").asBoolean(), c.get("name").asText());
        }
        // L-3: an env the server accepts, but for which the topic's team has no key, is VOIP_ENV_REFUSED
        assertEquals(VoipTokenRules.VOIP_ENV_REFUSED, srv.get("env_without_a_key_for_the_topics_team").get("expected").asText());
    }

    @Test
    void rateLimitExceeded_isTheRetryLaterCode_onEveryTokenRouteBean() throws Exception {
        assertTrue(VoipTokenRules.isRetryLater("RATE_LIMIT_EXCEEDED"));
        assertFalse(VoipTokenRules.isRetryLater("NONCE_INVALID"));
        assertFalse(VoipTokenRules.isRetryLater(null));
        VoipTokenResponseBean v = VoipTokenResponseBean.error(VoipTokenRules.RATE_LIMIT_EXCEEDED, "later");
        assertTrue(v.isRetryLater());
        assertFalse(VoipTokenResponseBean.error(VoipTokenRules.VOIP_DISABLED, "off").isRetryLater());
        assertFalse(VoipTokenResponseBean.success("ok", 1L).isRetryLater());
        assertTrue(io.takamaka.messages.chat.fcm.FcmTokenRegistrationResponseBean.error("RATE_LIMIT_EXCEEDED", "later").isRetryLater());
        assertTrue(io.takamaka.messages.chat.fcm.FcmTokenDeletionResponseBean.error("RATE_LIMIT_EXCEEDED", "later").isRetryLater());
        assertFalse(io.takamaka.messages.chat.fcm.FcmTokenDeletionResponseBean.error("DELETION_ERROR", "x").isRetryLater());
        // a helper, not a wire member: the JSON of the beans is unchanged
        for (Object bean : new Object[]{v, io.takamaka.messages.chat.fcm.FcmTokenRegistrationResponseBean.success(1L),
            io.takamaka.messages.chat.fcm.FcmTokenDeletionResponseBean.success(1L)}) {
            assertFalse(M.writeValueAsString(bean).toLowerCase().contains("retry"), M.writeValueAsString(bean));
        }
    }

    @Test
    void tokenHashVectors_preimageAndHash() throws Exception {
        JsonNode th = root.get("token_hash_vectors");
        assertEquals(3, th.size());
        for (JsonNode n : th) {
            String env = n.get("env").asText(), tp = n.get("tp").asText(), vt = n.get("vt").asText();
            byte[] pre = HexFormat.of().parseHex(n.get("preimage_utf8_hex").asText());
            // the separators, spelled out independently of the production helper
            assertEquals("tkm-voip-token-v1\n" + env + "\n" + tp + "\n" + vt, new String(pre, StandardCharsets.UTF_8));
            assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pre)), n.get("token_hash").asText());
            assertEquals(n.get("token_hash").asText(), VoipTokenRules.tokenHash(env, tp, vt));
            assertEquals(64, n.get("token_hash").asText().length());
        }
        // the environment and the topic are inside the hash: the same vt gives three different endpoints
        assertFalse(th.get(0).get("token_hash").asText().equals(th.get(1).get("token_hash").asText()));
    }

    @Test
    void serverInfoVectors_audiencePresentAt17_absentAt16() throws Exception {
        JsonNode si = root.get("serverinfo_vectors");
        assertEquals("1.7", si.get("manifest_version_current").asText());
        ServerInfoResponseBean b17 = M.treeToValue(si.get("manifest_1_7_json"), ServerInfoResponseBean.class);
        assertEquals("rschat:rig1", b17.getAudience());
        assertEquals("1.7", b17.getManifestVersion());
        assertFalse(si.get("manifest_1_6_json").has("audience"));
        ServerInfoResponseBean b16 = M.treeToValue(si.get("manifest_1_6_json"), ServerInfoResponseBean.class);
        assertNull(b16.getAudience(), "a 1.6 server has no audience: null, never empty");
        assertTrue(si.get("manifest_1_6_expected_audience").isNull());
    }
}
