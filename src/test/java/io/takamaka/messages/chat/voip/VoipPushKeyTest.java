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
import io.takamaka.messages.call.PushSeal;
import io.takamaka.messages.chat.core.NonceResponseBean;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.SimpleRequestHelper;
import io.takamaka.wallet.InstanceWalletKeyStoreBCED25519;
import io.takamaka.wallet.InstanceWalletKeystoreInterface;
import io.takamaka.wallet.utils.TkmTextUtils;
import java.math.BigInteger;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DR-074 amendment 2 §3.1: the sealed-ring pair {@code push_key} / {@code push_seal} of the VoIP-token content: the
 * bean's wire form, every new branch of {@link VoipTokenRules#check} and their order, the {@code push_key_id} helper,
 * the response echo, and what a server without the amendment answers (the client's retry trigger).
 */
class VoipPushKeyTest {

    static final String AUD = "rschat:rig1";
    static final String VT = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    static final String TP = "io.takamaka.tkmchat.test";
    static final String DID = "3f2a9c1e-7b4d-4e8a-9c2f-5d6e7f8a9b0c";
    static final String SUITE = PushSeal.SUITE;
    static final byte[] PK_BYTES = VoipTokenVectorGenerator.pushKeyBytes();
    static final String PK = VoipTokenVectorGenerator.b64(PK_BYTES);
    static InstanceWalletKeystoreInterface iwk;

    @BeforeAll
    static void setUp() throws Exception {
        iwk = new InstanceWalletKeyStoreBCED25519("voip_push_key_test_wallet", "voipPwd");
    }

    static NonceResponseBean nonce() {
        return new NonceResponseBean("81b641a3-51f0-4941-9912-68d86c2b0d2b", 1_700_000_000_000L, 60_000L);
    }

    static VoipTokenSignedContentBean content(String op, String pushKey, String pushSeal) {
        return new VoipTokenSignedContentBean(nonce(), op, AUD, VT, "sandbox", TP, DID, pushKey, pushSeal);
    }

    static VoipTokenRules.Refusal check(String op, String pushKey, String pushSeal) {
        return VoipTokenRules.check(content(op, pushKey, pushSeal), op, AUD);
    }

    static String json(Object o) throws Exception {
        return TkmTextUtils.getJacksonMapper().writeValueAsString(o);
    }

    // ---- the bean ----

    @Test
    void sevenMemberContent_isByteIdentical_withTheSevenArgConstructor() throws Exception {
        VoipTokenSignedContentBean seven = new VoipTokenSignedContentBean(nonce(), "register", AUD, VT, "sandbox", TP, DID);
        VoipTokenSignedContentBean nineNull = content("register", null, null);
        String canon = SimpleRequestHelper.getCanonicalJson(seven);
        assertEquals(canon, SimpleRequestHelper.getCanonicalJson(nineNull));
        assertFalse(canon.contains("push_"), canon);
        // a null of the seven is still signed explicitly (NON_NULL is on the two new fields only, never the class)
        VoipTokenSignedContentBean nullDid = new VoipTokenSignedContentBean(nonce(), "register", AUD, VT, "sandbox", TP,
                null, null, null);
        assertTrue(SimpleRequestHelper.getCanonicalJson(nullDid).contains("\"did\":null"));
        assertEquals(seven, nineNull);
    }

    @Test
    void nineMemberContent_wireNamesAndOrder() throws Exception {
        String canon = SimpleRequestHelper.getCanonicalJson(content("register", PK, SUITE));
        assertEquals("{\"aud\":\"rschat:rig1\",\"did\":\"" + DID + "\",\"env\":\"sandbox\",\"nonce\":{\"liveness\":60000,"
                + "\"nonce\":\"81b641a3-51f0-4941-9912-68d86c2b0d2b\",\"timestamp\":1700000000000},\"op\":\"register\","
                + "\"push_key\":\"" + PK + "\",\"push_seal\":\"tkm-push/v1\",\"tp\":\"" + TP + "\",\"vt\":\"" + VT + "\"}",
                canon);
        // one of the pair: the other is omitted, never written as null
        assertFalse(SimpleRequestHelper.getCanonicalJson(content("register", PK, null)).contains("push_seal"));
        assertFalse(SimpleRequestHelper.getCanonicalJson(content("register", null, SUITE)).contains("push_key"));
    }

    @Test
    void thePairParses_asKnownMembers_notUnknownKeys() throws Exception {
        String wire = json(content("register", PK, SUITE));
        for (ObjectMapper m : new ObjectMapper[]{TkmTextUtils.getJacksonMapper(), VoipTokenVectorGenerator.LENIENT}) {
            VoipTokenSignedContentBean back = m.readValue(wire, VoipTokenSignedContentBean.class);
            assertFalse(back.hasUnknownKeys(), "push_key / push_seal are two of the nine");
            assertEquals(PK, back.getPushKey());
            assertEquals(SUITE, back.getPushSeal());
            assertNull(VoipTokenRules.check(back, "register", AUD));
        }
        // a tenth key is still collected and refused
        String tenth = wire.replace("\"push_seal\":", "\"push_mode\":\"x\",\"push_seal\":");
        VoipTokenSignedContentBean t = VoipTokenVectorGenerator.LENIENT.readValue(tenth, VoipTokenSignedContentBean.class);
        assertTrue(t.hasUnknownKeys());
        assertEquals(VoipTokenRules.VALIDATION_ERROR, VoipTokenRules.check(t, "register", AUD).code());
    }

    @Test
    void thePushKey_isNotInToString() {
        String s = content("register", PK, SUITE).toString();
        assertFalse(s.contains(PK), s);
        assertTrue(s.contains("pushSeal=" + SUITE), s);
    }

    // ---- the rules: each branch ----

    @Test
    void noPair_passes_onBothOps() {
        assertNull(check("register", null, null));
        assertNull(check("unregister", null, null));
    }

    @Test
    void validPair_onRegister_passes() {
        assertNull(check("register", PK, SUITE));
    }

    @Test
    void onlyOneOfThePair_isInvalidPushKey() {
        for (VoipTokenRules.Refusal r : new VoipTokenRules.Refusal[]{check("register", PK, null),
            check("register", null, SUITE)}) {
            assertEquals(VoipTokenRules.INVALID_PUSH_KEY, r.code());
            assertEquals("push_key and push_seal come together", r.message());
        }
    }

    @Test
    void thePairOnUnregister_isValidationError() {
        VoipTokenRules.Refusal r = check("unregister", PK, SUITE);
        assertEquals(VoipTokenRules.VALIDATION_ERROR, r.code());
        assertEquals("push_key is for register only", r.message());
    }

    @Test
    void aSuiteOtherThanTheOne_isInvalidPushKey_neverNormalised() {
        for (String s : new String[]{"tkm-push/v2", "TKM-PUSH/V1", " tkm-push/v1", "tkm-push/v1 ", ""}) {
            VoipTokenRules.Refusal r = check("register", PK, s);
            assertEquals(VoipTokenRules.INVALID_PUSH_KEY, r.code(), "[" + s + "]");
            assertFalse(r.message().contains(PK));
        }
    }

    @Test
    void everyKeyRefusal_isInvalidPushKey_namingTheReason_neverTheValue() {
        byte[] hb = PK_BYTES.clone();
        hb[31] |= (byte) 0x80;
        BigInteger p = VoipTokenVectorGenerator.P25519;
        String[][] cases = {
            {java.util.Base64.getEncoder().encodeToString(PK_BYTES), "BAD_ENCODING"},
            {PK.substring(0, PK.length() - 1), "BAD_ENCODING"},
            {PK + "\n", "BAD_ENCODING"},
            {VoipTokenVectorGenerator.b64(Arrays.copyOf(PK_BYTES, 31)), "BAD_KEY_LENGTH"},
            {VoipTokenVectorGenerator.b64(Arrays.copyOf(PK_BYTES, 33)), "BAD_KEY_LENGTH"},
            {"", "BAD_KEY_LENGTH"},
            {VoipTokenVectorGenerator.b64(hb), "HIGH_BIT"},
            {VoipTokenVectorGenerator.b64(VoipTokenVectorGenerator.le(p)), "NON_CANONICAL"},
            {VoipTokenVectorGenerator.b64(VoipTokenVectorGenerator.le(p.add(BigInteger.valueOf(9)))), "NON_CANONICAL"},
            {VoipTokenVectorGenerator.b64(new byte[32]), "LOW_ORDER"},
            {VoipTokenVectorGenerator.b64(VoipTokenVectorGenerator.le(BigInteger.ONE)), "LOW_ORDER"},
            {VoipTokenVectorGenerator.b64(java.util.HexFormat.of().parseHex(VoipTokenVectorGenerator.ORDER8_HEX)), "LOW_ORDER"},
        };
        for (String[] c : cases) {
            VoipTokenRules.Refusal r = check("register", c[0], SUITE);
            assertEquals(VoipTokenRules.INVALID_PUSH_KEY, r.code(), c[1]);
            assertEquals("push_key refused: " + c[1], r.message());
            if (!c[0].isEmpty()) {
                assertFalse(r.message().contains(c[0].trim()), "the value is never in the message");
            }
        }
    }

    // ---- the rules: the order ----

    @Test
    void refusalOrder_theSevenFirst_thenOneOfPair_thenRegisterOnly_thenSuite_thenKey() {
        String lowOrder = VoipTokenVectorGenerator.b64(new byte[32]);
        // every check of the seven speaks before the pair
        VoipTokenSignedContentBean badVt = content("register", lowOrder, "tkm-push/v2");
        badVt.setVt(VT.toUpperCase());
        assertEquals("vt must be lowercase hex, even length, 64 to 200 characters",
                VoipTokenRules.check(badVt, "register", AUD).message());
        VoipTokenSignedContentBean missing = content("register", PK, null);
        missing.setDid(null);
        assertEquals(VoipTokenRules.VOIP_FIELD_MISSING, VoipTokenRules.check(missing, "register", AUD).code());
        VoipTokenSignedContentBean unknown = content("register", PK, null);
        unknown.putUnknownKey("x", 1);
        assertEquals("the signed content has a key outside the seven",
                VoipTokenRules.check(unknown, "register", AUD).message());
        assertEquals(VoipTokenRules.OP_MISMATCH, VoipTokenRules.check(content("register", PK, null), "unregister", AUD).code());
        assertEquals(VoipTokenRules.AUD_MISMATCH, VoipTokenRules.check(content("register", PK, null), "register",
                "rschat:rig2").code());
        // one of the pair beats register-only
        assertEquals("push_key and push_seal come together", check("unregister", PK, null).message());
        assertEquals("push_key and push_seal come together", check("unregister", null, "tkm-push/v2").message());
        // register-only beats the suite and the key
        assertEquals("push_key is for register only", check("unregister", lowOrder, "tkm-push/v2").message());
        // the suite beats the key
        assertEquals("push_seal is not a supported suite", check("register", lowOrder, "tkm-push/v2").message());
        // and the key last
        assertEquals("push_key refused: LOW_ORDER", check("register", lowOrder, SUITE).message());
    }

    // ---- push_key_id ----

    @Test
    void pushKeyId_isTheLowerHexKid_ofAValidKey_only() {
        assertEquals(PushSeal.kidHex(PK_BYTES), VoipTokenRules.pushKeyId(PK));
        assertTrue(VoipTokenRules.pushKeyId(PK).matches("[0-9a-f]{16}"));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> VoipTokenRules.pushKeyId(VoipTokenVectorGenerator.b64(new byte[32])));
        assertEquals("push_key refused: LOW_ORDER", ex.getMessage());
        assertThrows(IllegalArgumentException.class, () -> VoipTokenRules.pushKeyId(null));
    }

    @Test
    void response_echoesPushKeyId_onlyWhenSet() throws Exception {
        String kid = VoipTokenRules.pushKeyId(PK);
        assertEquals("{\"success\":true,\"message\":\"registered\",\"error_code\":null,\"registration_time\":1700000000123}",
                json(VoipTokenResponseBean.success("registered", 1_700_000_000_123L)));
        assertEquals("{\"success\":true,\"message\":\"registered\",\"error_code\":null,\"registration_time\":1700000000123}",
                json(VoipTokenResponseBean.success("registered", 1_700_000_000_123L, null)));
        VoipTokenResponseBean stored = VoipTokenResponseBean.success("registered", 1_700_000_000_123L, kid);
        assertEquals("{\"success\":true,\"message\":\"registered\",\"error_code\":null,\"registration_time\":1700000000123,"
                + "\"push_key_id\":\"" + kid + "\"}", json(stored));
        assertEquals(stored, TkmTextUtils.getJacksonMapper().readValue(json(stored), VoipTokenResponseBean.class));
        assertFalse(json(VoipTokenResponseBean.error(VoipTokenRules.INVALID_PUSH_KEY, "x")).contains("push_key_id"));
        // the four-argument constructor still compiles with its old meaning
        assertNull(new VoipTokenResponseBean(true, "m", null, 1L).getPushKeyId());
    }

    // ---- signing, and the server without the amendment ----

    @Test
    void signedWithThePair_verifiesThroughItsOwnCase_andPassesTheCheck() throws Exception {
        VoipTokenRequestBean req = ChatCryptoUtils.getSignedVoipTokenRequest(nonce(), "register", AUD, VT, "sandbox", TP,
                DID, PK, SUITE, iwk, 0);
        assertNull(VoipTokenRules.verifySignature(req));
        VoipTokenRequestBean back = VoipTokenVectorGenerator.LENIENT.readValue(json(req), VoipTokenRequestBean.class);
        assertNull(VoipTokenRules.verifySignature(back));
        assertNull(VoipTokenRules.check(back.getVoipTokenSignedContentBean(), "register", AUD));
        // the overload without the pair signs exactly what the nine-arg one signs with nulls
        VoipTokenRequestBean seven = ChatCryptoUtils.getSignedVoipTokenRequest(nonce(), "register", AUD, VT, "sandbox", TP,
                DID, iwk, 0);
        VoipTokenRequestBean nulls = ChatCryptoUtils.getSignedVoipTokenRequest(nonce(), "register", AUD, VT, "sandbox", TP,
                DID, null, null, iwk, 0);
        assertEquals(json(seven), json(nulls));
    }

    @Test
    void tamperingWithThePair_isASignatureError() throws Exception {
        for (int i = 0; i < 3; i++) {
            VoipTokenRequestBean req = ChatCryptoUtils.getSignedVoipTokenRequest(nonce(), "register", AUD, VT, "sandbox",
                    TP, DID, PK, SUITE, iwk, 0);
            switch (i) {
                case 0 -> req.getVoipTokenSignedContentBean().setPushKey(VoipTokenVectorGenerator.b64(
                        VoipTokenVectorGenerator.le(BigInteger.valueOf(9))));
                case 1 -> req.getVoipTokenSignedContentBean().setPushSeal("tkm-push/v2");
                default -> {
                    req.getVoipTokenSignedContentBean().setPushKey(null);
                    req.getVoipTokenSignedContentBean().setPushSeal(null);
                }
            }
            assertEquals(VoipTokenRules.SIGNATURE_ERROR, VoipTokenRules.verifySignature(req).code(), "case " + i);
        }
    }

    /**
     * An older server (the bean of seven) drops {@code push_key} / {@code push_seal} as unknown keys and re-derives the
     * canonical form without them, so the signature over the nine fails: {@code SIGNATURE_ERROR}, before the nonce
     * is spent. That code on a request carrying the pair is the client's trigger to retry once without it.
     */
    @Test
    void anOldServer_thatDropsThePair_refusesWithSignatureError() throws Exception {
        VoipTokenRequestBean req = ChatCryptoUtils.getSignedVoipTokenRequest(nonce(), "register", AUD, VT, "sandbox", TP,
                DID, PK, SUITE, iwk, 0);
        ObjectNode wire = (ObjectNode) new ObjectMapper().readTree(json(req));
        ObjectNode c = (ObjectNode) wire.get("voip_token_signed_content");
        assertTrue(c.has("push_key") && c.has("push_seal"));
        c.remove("push_key");
        c.remove("push_seal");
        VoipTokenRequestBean oldView = VoipTokenVectorGenerator.LENIENT.treeToValue(wire, VoipTokenRequestBean.class);
        VoipTokenRules.Refusal r = VoipTokenRules.verifySignature(oldView);
        assertEquals(VoipTokenRules.SIGNATURE_ERROR, r.code());
        // and the same content without the pair, signed as such, is fine on that server
        VoipTokenRequestBean retry = ChatCryptoUtils.getSignedVoipTokenRequest(nonce(), "register", AUD, VT, "sandbox", TP,
                DID, iwk, 0);
        JsonNode retryWire = new ObjectMapper().readTree(json(retry));
        assertFalse(retryWire.get("voip_token_signed_content").has("push_key"));
        assertNull(VoipTokenRules.verifySignature(VoipTokenVectorGenerator.LENIENT.treeToValue(retryWire,
                VoipTokenRequestBean.class)));
    }
}
