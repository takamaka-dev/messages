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

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.takamaka.messages.call.CallCrypto;
import io.takamaka.messages.call.PushSeal;
import io.takamaka.messages.chat.constant.ChatServerEndpoints;
import io.takamaka.messages.chat.core.NonceResponseBean;
import io.takamaka.messages.chat.core.ServerInfoResponseBean;
import io.takamaka.messages.chat.fcm.FcmTokenRegistrationRequestBean;
import io.takamaka.messages.chat.fcm.FcmTokenRegistrationSignedContentBean;
import io.takamaka.messages.exception.ChatMessageException;
import io.takamaka.messages.utils.CHAT_MESSAGE_TYPES;
import io.takamaka.messages.utils.ChatCryptoUtils;
import io.takamaka.messages.utils.SimpleRequestHelper;
import io.takamaka.wallet.TkmCypherProviderBCED25519;
import io.takamaka.wallet.beans.TkmCypherBean;
import io.takamaka.wallet.utils.KeyContexts;
import io.takamaka.wallet.utils.SeedGenerator;
import io.takamaka.wallet.utils.SeededRandom;
import io.takamaka.wallet.utils.TkmTextUtils;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator;
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.util.encoders.UrlBase64;
import org.erdtman.jcs.JsonCanonicalizer;

/**
 * Generates {@code java_voip_token_vectors.json} (DR-074 §11): the Java reference output a Dart (or any other) port
 * of the VoIP-token request must reproduce and judge identically. Deterministic: a mnemonic-derived Ed25519 key (the
 * shell_user fixture identity of the other parity generators, index 4), a fixed nonce, a fixed audience; Ed25519
 * signatures are deterministic, so a port must reproduce every signature byte for byte.
 *
 * <p>Each case is a FULL signed envelope plus the verdict the Java reference gives it on a named route:
 * {@code OK}, or the {@code error_code} of the refusal. The verdict is computed by {@link #verdict}, which is the
 * server's order (§5.5 steps 3 and 5 to 8): the signature through {@code VoipTokenRules.verifySignature}, then
 * {@code VoipTokenRules.check}. {@link VoipTokenVectorFileTest} asserts the committed file equals {@link #render()}.</p>
 *
 * <p>Regenerate deliberately: run {@link #main} with the target path(s), e.g.
 * {@code src/test/resources/voip/java_voip_token_vectors.json} and the rsclient-flutter fixtures copy.</p>
 *
 * <p>It also generates {@code java_voip_push_key_vectors.json} ({@link #renderPushKey()}, DR-074 amendment 2 §3.1,
 * §6): the sealed-ring pair {@code push_key} / {@code push_seal} in the signed content, with the same signer, nonce
 * and audience. The seven-member file above is FROZEN: the amendment adds no case to it and changes none of its bytes
 * ({@code VoipTokenVectorFileTest} pins its SHA-256). Regenerate the push-key file deliberately:
 * {@code mvn -o test -Dtest=VoipTokenVectorFileTest -Dvoip.push.key.vectors.write=true}.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
public final class VoipTokenVectorGenerator {

    private VoipTokenVectorGenerator() {
    }

    static final List<String> MNEMONIC = Arrays.asList(
            "sample", "half", "mammal", "radar", "hold", "fit", "era", "dilemma",
            "manage", "movie", "razor", "saddle", "point", "dial", "sadness", "north",
            "item", "naive", "gate", "hockey", "sample", "script", "embark", "purse", "myth");
    static final int KEY_INDEX = 4;
    static final String AUDIENCE = "rschat:rig1";
    static final String OTHER_AUDIENCE = "rschat:rig2";
    static final String TOPIC = "io.takamaka.tkmchat.test";
    static final String DID = "3f2a9c1e-7b4d-4e8a-9c2f-5d6e7f8a9b0c";
    static final String VT_64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    static final String VT_200 = "a1b2c3d4e5f60718293a4b5c6d7e8f90".repeat(7).substring(0, 200);
    static final String ED25519 = KeyContexts.WalletCypher.Ed25519BC.name();
    static final String VOIP_TYPE = CHAT_MESSAGE_TYPES.VOIP_TOKEN_REGISTRATION.name();
    static final String CONTENT_KEY = "voip_token_signed_content";

    /** The decoder of a server route: unknown members do not fail the parse (Spring's Jackson decoder). */
    static final ObjectMapper LENIENT = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private static final ObjectMapper M = new ObjectMapper();

    private static AsymmetricCipherKeyPair keyPair;
    private static String signer;

    static NonceResponseBean nonce() {
        return new NonceResponseBean("11111111-2222-3333-4444-555555555555", 1_700_000_000_000L, 60_000L);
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

    static String sign(String canonical) {
        TkmCypherBean s = TkmCypherProviderBCED25519.sign(keyPair, canonical);
        if (!s.isValid()) {
            throw new IllegalStateException("sign failed", s.getEx());
        }
        return s.getSignature();
    }

    /**
     * The Java reference verdict of one envelope on a VoIP route: {@code OK} or the refusal's {@code error_code}.
     * Parsed as a server route parses it (unknown members tolerated by the decoder), then the signature, then the
     * content check.
     */
    static String verdict(JsonNode envelope, String routeOp, String serverAudience) throws Exception {
        VoipTokenRequestBean req = LENIENT.treeToValue(envelope, VoipTokenRequestBean.class);
        VoipTokenRules.Refusal r = VoipTokenRules.verifySignature(req);
        if (r == null) {
            r = VoipTokenRules.check(req.getVoipTokenSignedContentBean(), routeOp, serverAudience);
        }
        return r == null ? "OK" : r.code();
    }

    /** The verdict of the FCM verifier case for an envelope sent to an FCM token route: {@code OK} or SIGNATURE_ERROR. */
    static String fcmVerdict(JsonNode envelope) throws Exception {
        FcmTokenRegistrationRequestBean req = LENIENT.treeToValue(envelope, FcmTokenRegistrationRequestBean.class);
        try {
            ChatCryptoUtils.verifySignedMessage(TkmTextUtils.getJacksonMapper().writeValueAsString(req));
            return req.getFcmTokenRegistrationSignedContentBean() == null ? VoipTokenRules.VALIDATION_ERROR : "OK";
        } catch (ChatMessageException ex) {
            return VoipTokenRules.SIGNATURE_ERROR;
        }
    }

    private static ObjectNode envelope(JsonNode content, String signature, String messageType, String contentKey) {
        ObjectNode e = M.createObjectNode();
        e.put("from", signer);
        e.put("signature", signature);
        e.put("message_type", messageType);
        e.put("signature_type", ED25519);
        e.set(contentKey, content);
        return e;
    }

    private static ObjectNode contentNode(String op, String aud, String vt, String env, String tp, String did) {
        return M.valueToTree(new VoipTokenSignedContentBean(nonce(), op, aud, vt, env, tp, did));
    }

    private static String canonical(JsonNode n) throws Exception {
        return new JsonCanonicalizer(M.writeValueAsString(n)).getEncodedString();
    }

    private static ObjectNode caseNode(ArrayNode out, String name, String desc, String route, String routeOp,
            String signedCanonical, ObjectNode envelope, String stage) throws Exception {
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("desc", desc);
        c.put("route", route);
        c.put("signed_canonical_jcs", signedCanonical);
        c.put("signed_canonical_utf8_hex", HexFormat.of().formatHex(signedCanonical.getBytes(StandardCharsets.UTF_8)));
        c.put("signature_b64url", envelope.get("signature").asText());
        c.set("envelope_json", envelope);
        String v = verdict(envelope, routeOp, AUDIENCE);
        c.put("expected", v);
        if (!"OK".equals(v)) {
            c.put("refused_at", stage);
            c.put("nonce_consumed", false);
        }
        return c;
    }

    /** A content signed exactly as built: the ordinary client path. */
    private static ObjectNode signedCase(ArrayNode out, String name, String desc, String route, String routeOp,
            ObjectNode content, String stage) throws Exception {
        String canon = canonical(content);
        return caseNode(out, name, desc, route, routeOp, canon, envelope(content, sign(canon), VOIP_TYPE, CONTENT_KEY), stage);
    }

    /** One server-state case: {@code keys} rows are {team id, comma-separated environments, comma-separated topics}. */
    private static void serverCase(ArrayNode out, String name, String desc, String positiveVector, boolean apnsEnabled,
            String[] acceptedEnvironments, String[][] keys, boolean fromRegistered, boolean nonceUsable, String expected,
            boolean nonceConsumed) {
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("desc", desc);
        c.put("envelope_of_positive_vector", positiveVector);
        ObjectNode s = c.putObject("server");
        s.put("audience", AUDIENCE);
        s.put("apns_enabled", apnsEnabled);
        ArrayNode envs = s.putArray("accepted_environments");
        for (String e : acceptedEnvironments) {
            envs.add(e);
        }
        ArrayNode ks = s.putArray("keys");
        for (String[] k : keys) {
            ObjectNode kn = ks.addObject();
            kn.put("team_id", k[0]);
            ArrayNode ke = kn.putArray("environments");
            for (String e : k[1].split(",")) {
                ke.add(e);
            }
            ArrayNode kt = kn.putArray("topics");
            for (String t : k[2].split(",")) {
                kt.add(t);
            }
        }
        s.put("from_is_registered", fromRegistered);
        s.put("nonce_is_usable", nonceUsable);
        c.put("expected", expected);
        c.put("nonce_consumed", nonceConsumed);
    }

    public static String render() throws Exception {
        initKey();
        final String reg = ChatServerEndpoints.REGISTER_VOIP_TOKEN;
        final String unreg = ChatServerEndpoints.UNREGISTER_VOIP_TOKEN;
        final String R = VoipTokenRules.OP_REGISTER;
        final String U = VoipTokenRules.OP_UNREGISTER;
        final String SB = VoipTokenRules.ENV_SANDBOX;
        final String PR = VoipTokenRules.ENV_PRODUCTION;

        ObjectNode root = M.createObjectNode();
        root.put("version", "1.0.0");
        root.put("generated_by", "VoipTokenVectorGenerator.java");
        root.put("source", "Messages (Java reference)");
        root.put("decision", "DR-074 revision 3: registervoiptoken / unregistervoiptoken, serverinfo.audience (manifest 1.7)");

        ObjectNode k = root.putObject("voip_token_constants");
        k.put("endpoint_register", reg);
        k.put("endpoint_unregister", unreg);
        k.put("message_type", VOIP_TYPE);
        k.put("signature_type", ED25519);
        k.put("content_key", CONTENT_KEY);
        k.put("op_register", R);
        k.put("op_unregister", U);
        k.put("env_sandbox", SB);
        k.put("env_production", PR);
        k.put("vt_pattern", "^" + VoipTokenRules.VT.pattern() + "$ and an even length");
        k.put("tp_pattern", "^" + VoipTokenRules.TP.pattern() + "$");
        k.put("did_pattern", "^" + VoipTokenRules.DID.pattern() + "$");
        k.put("token_hash_domain", VoipTokenRules.TOKEN_HASH_DOMAIN);
        k.put("server_audience", AUDIENCE);
        k.put("note", "All seven content members are required and non-null. The server normalises nothing. "
                + "'expected' is the Java reference verdict on 'route' for a server whose audience is server_audience: "
                + "OK or the error_code. Order: signature, then missing member, unknown key, op, aud, vt, env, tp, did. "
                + "No refusal listed here consumes the nonce.");
        ArrayNode codes = k.putArray("error_codes");
        for (String c : new String[]{VoipTokenRules.RATE_LIMIT_EXCEEDED, VoipTokenRules.VALIDATION_ERROR,
            VoipTokenRules.SIGNATURE_ERROR, VoipTokenRules.NONCE_INVALID, VoipTokenRules.VOIP_FIELD_MISSING,
            VoipTokenRules.OP_MISMATCH, VoipTokenRules.AUD_MISMATCH, VoipTokenRules.VOIP_DISABLED,
            VoipTokenRules.VOIP_TOPIC_REFUSED, VoipTokenRules.VOIP_ENV_REFUSED, VoipTokenRules.VOIP_TOKEN_IDENTITY_CAP,
            VoipTokenRules.USER_NOT_REGISTERED, VoipTokenRules.VOIP_TOKEN_ERROR}) {
            codes.add(c);
        }

        ObjectNode ident = root.putObject("signer_identity");
        ident.put("mnemonic", String.join(" ", MNEMONIC));
        ident.put("key_index", KEY_INDEX);
        ident.put("signer_public_key", signer);
        root.set("nonce", M.valueToTree(nonce()));

        // ---- positive ----
        ArrayNode pos = root.putArray("positive_vectors");
        signedCase(pos, "register_sandbox", "register, a sandbox token of 64 hex characters", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID), null);
        signedCase(pos, "register_production", "register, a production token", reg, R,
                contentNode(R, AUDIENCE, VT_64, PR, TOPIC, DID), null);
        signedCase(pos, "unregister", "unregister of the same token", unreg, U,
                contentNode(U, AUDIENCE, VT_64, SB, TOPIC, DID), null);
        signedCase(pos, "register_token_200", "register, a token of 200 hex characters (the upper bound)", reg, R,
                contentNode(R, AUDIENCE, VT_200, PR, TOPIC, DID), null);
        signedCase(pos, "register_did_sha256_hex", "register, did = a 64-character hex id (the wallet's Android-id form)",
                reg, R, contentNode(R, AUDIENCE, VT_64, PR, "io.takamaka.wallet",
                        "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"), null);
        for (JsonNode c : pos) {
            JsonNode content = c.get("envelope_json").get(CONTENT_KEY);
            ((ObjectNode) c).put("token_hash", VoipTokenRules.tokenHash(content.get("env").asText(),
                    content.get("tp").asText(), content.get("vt").asText()));
        }

        // ---- negative ----
        ArrayNode neg = root.putArray("negative_vectors");
        final String check = "content_check";
        final String sig = "signature";
        signedCase(neg, "vt_uppercase_hex", "uppercase hex in vt: refused, never lowercased", reg, R,
                contentNode(R, AUDIENCE, VT_64.toUpperCase(), SB, TOPIC, DID), check);
        signedCase(neg, "vt_odd_length", "vt of 65 characters", reg, R,
                contentNode(R, AUDIENCE, VT_64 + "a", SB, TOPIC, DID), check);
        signedCase(neg, "vt_too_short", "vt of 62 characters", reg, R,
                contentNode(R, AUDIENCE, VT_64.substring(2), SB, TOPIC, DID), check);
        signedCase(neg, "op_not_the_routes", "a validly signed unregister sent to registervoiptoken", reg, R,
                contentNode(U, AUDIENCE, VT_64, SB, TOPIC, DID), check);
        signedCase(neg, "op_not_the_routes_reverse", "a validly signed register sent to unregistervoiptoken", unreg, U,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID), check);
        signedCase(neg, "op_unknown", "op = delete", reg, R,
                contentNode("delete", AUDIENCE, VT_64, SB, TOPIC, DID), check);
        signedCase(neg, "env_unknown", "env = development", reg, R,
                contentNode(R, AUDIENCE, VT_64, "development", TOPIC, DID), check);
        signedCase(neg, "tp_forbidden_character", "a topic with a slash", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, "io.takamaka/tkmchat", DID), check);
        signedCase(neg, "did_too_short", "did of 7 characters", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, "abcdefg"), check);
        signedCase(neg, "aud_wrong", "aud of another network, validly signed: the nonce is NOT consumed", reg, R,
                contentNode(R, OTHER_AUDIENCE, VT_64, SB, TOPIC, DID), check);
        signedCase(neg, "did_null", "the client signed a canonical form containing \"did\":null: the signature VERIFIES "
                + "(the Java mapper keeps nulls), the refusal comes from the field check after it", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, null), check);

        // did absent: the client signed a canonical form WITHOUT the key; the server re-derives "did":null
        ObjectNode absent = contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID);
        absent.remove("did");
        String absentCanon = canonical(absent);
        caseNode(neg, "did_absent", "the client signed a canonical form without the did key: the server re-derives "
                + "\"did\":null from the parsed bean, so the signature fails", reg, R, absentCanon,
                envelope(absent, sign(absentCanon), VOIP_TYPE, CONTENT_KEY), sig);

        // an eighth key, signed
        ObjectNode extra = contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID);
        extra.put("platform", "ios");
        String extraCanon = canonical(extra);
        caseNode(neg, "extra_key_signed", "an eighth key inside the signed canonical form: the server's re-derived form "
                + "lacks it, so the signature fails", reg, R, extraCanon,
                envelope(extra, sign(extraCanon), VOIP_TYPE, CONTENT_KEY), sig);

        // an eighth key, added after signing
        ObjectNode good = contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID);
        String goodCanon = canonical(good);
        String goodSig = sign(goodCanon);
        ObjectNode unsignedExtra = good.deepCopy();
        unsignedExtra.put("platform", "ios");
        caseNode(neg, "extra_key_unsigned", "an eighth key added to the wire object but not signed: the signature "
                + "verifies over the seven, and the content check refuses the unknown key", reg, R, goodCanon,
                envelope(unsignedExtra, goodSig, VOIP_TYPE, CONTENT_KEY), check);

        // one byte of the content changed after signing
        ObjectNode tampered = good.deepCopy();
        tampered.put("vt", VT_64.substring(0, 63) + "0");
        caseNode(neg, "content_changed_after_signing", "the last character of vt changed after signing", reg, R, goodCanon,
                envelope(tampered, goodSig, VOIP_TYPE, CONTENT_KEY), sig);

        // the envelope type is outside the signature: a valid content under another message_type
        caseNode(neg, "voip_content_under_fcm_type", "a valid VoIP content with message_type = FCM_TOKEN_REGISTRATION sent "
                + "to registervoiptoken: refused (the route accepts its own type only)", reg, R, goodCanon,
                envelope(good, goodSig, CHAT_MESSAGE_TYPES.FCM_TOKEN_REGISTRATION.name(), CONTENT_KEY), sig);

        // a valid FCM content under the VoIP type: the type's own case reads voip_token_signed_content only
        FcmTokenRegistrationSignedContentBean fcm = new FcmTokenRegistrationSignedContentBean(nonce(),
                "fixed-fcm-token-XYZ", "ios", DID);
        String fcmCanon = SimpleRequestHelper.getCanonicalJson(fcm);
        String fcmSig = sign(fcmCanon);
        caseNode(neg, "fcm_content_under_voip_type", "a valid FCM registration content with message_type = "
                + "VOIP_TOKEN_REGISTRATION sent to registervoiptoken", reg, R, fcmCanon,
                envelope(M.valueToTree(fcm), fcmSig, VOIP_TYPE, "fcm_token_registration_signed_content"), sig);

        // the reverse direction, judged by the FCM verifier case
        ArrayNode cross = root.putArray("cross_type_vectors");
        ObjectNode x1 = cross.addObject();
        x1.put("name", "voip_envelope_on_an_fcm_route");
        x1.put("desc", "the valid register_sandbox envelope, as is, sent to registerfcmtoken: its type has no FCM content");
        x1.put("route", ChatServerEndpoints.REGISTER_FCM_TOKEN);
        ObjectNode x1e = envelope(good, goodSig, VOIP_TYPE, CONTENT_KEY);
        x1.set("envelope_json", x1e);
        x1.put("expected", fcmVerdict(x1e));
        ObjectNode x2 = cross.addObject();
        x2.put("name", "voip_content_relabelled_fcm_on_an_fcm_route");
        x2.put("desc", "the same content relabelled FCM_TOKEN_REGISTRATION, sent to registerfcmtoken: the FCM case "
                + "reads fcm_token_registration_signed_content only");
        x2.put("route", ChatServerEndpoints.REGISTER_FCM_TOKEN);
        ObjectNode x2e = envelope(good, goodSig, CHAT_MESSAGE_TYPES.FCM_TOKEN_REGISTRATION.name(), CONTENT_KEY);
        x2.set("envelope_json", x2e);
        x2.put("expected", fcmVerdict(x2e));

        // ---- refusals that depend on the SERVER's state (steps 10 to 12 of 5.5), declared here, run by rschat ----
        // Each names a positive vector's envelope, a server state, and the code the route must answer. Messages
        // cannot compute these (they need the server); rschat's VoipTokenServiceOrderTest executes every one.
        ArrayNode srv = root.putArray("server_refusal_vectors");
        serverCase(srv, "apns_off", "the server's APNs sender is off: never a success that stores nothing",
                "register_sandbox", false, new String[]{SB, PR}, new String[][]{{"TEAMA", SB + "," + PR, TOPIC}},
                true, true, VoipTokenRules.VOIP_DISABLED, false);
        serverCase(srv, "apns_off_unregister_still_works", "unregister works whatever the switch says",
                "unregister", false, new String[]{SB, PR}, new String[][]{{"TEAMA", SB + "," + PR, TOPIC}},
                true, true, "OK", true);
        serverCase(srv, "topic_not_on_the_allow_list", "tp is a bundle id the operator did not list",
                "register_did_sha256_hex", true, new String[]{SB, PR}, new String[][]{{"TEAMA", SB + "," + PR, TOPIC}},
                true, true, VoipTokenRules.VOIP_TOPIC_REFUSED, false);
        serverCase(srv, "env_not_accepted_by_this_server", "a sandbox token on a server that accepts production only",
                "register_sandbox", true, new String[]{PR}, new String[][]{{"TEAMA", SB + "," + PR, TOPIC}},
                true, true, VoipTokenRules.VOIP_ENV_REFUSED, false);
        serverCase(srv, "env_without_a_key_for_the_topics_team", "the server accepts sandbox, but the team that owns "
                + "this topic has a production key only (another team holds the sandbox key): the row could never be "
                + "pushed to", "register_sandbox", true, new String[]{SB, PR},
                new String[][]{{"TEAMA", PR, TOPIC}, {"TEAMB", SB, "io.takamaka.wallet"}},
                true, true, VoipTokenRules.VOIP_ENV_REFUSED, false);
        serverCase(srv, "from_not_registered", "from is not a registered user: checked before the nonce is consumed",
                "register_production", true, new String[]{SB, PR}, new String[][]{{"TEAMA", SB + "," + PR, TOPIC}},
                false, true, VoipTokenRules.USER_NOT_REGISTERED, false);
        serverCase(srv, "nonce_unknown_or_spent", "the nonce is unknown, expired or already used",
                "register_production", true, new String[]{SB, PR}, new String[][]{{"TEAMA", SB + "," + PR, TOPIC}},
                true, false, VoipTokenRules.NONCE_INVALID, false);

        // ---- token_hash ----
        ArrayNode th = root.putArray("token_hash_vectors");
        String[][] triples = {
            {SB, TOPIC, VT_64},
            {PR, TOPIC, VT_64},
            {PR, "io.takamaka.wallet", VT_200}
        };
        for (String[] t : triples) {
            ObjectNode n = th.addObject();
            n.put("env", t[0]);
            n.put("tp", t[1]);
            n.put("vt", t[2]);
            n.put("preimage_utf8_hex", HexFormat.of().formatHex(VoipTokenRules.tokenHashPreimage(t[0], t[1], t[2])));
            n.put("token_hash", VoipTokenRules.tokenHash(t[0], t[1], t[2]));
        }

        // ---- serverinfo (manifest 1.7) ----
        // FROZEN at 1.7, the manifest that introduced `audience` (this file is mirrored byte for byte by the Dart
        // port). Manifest 1.8 (DR-074 amendment 1, fcmTokenCapabilities) is covered by java_fcm_cap_vectors.json;
        // a 1.7 server has no such member, so it is removed here rather than written as null.
        ObjectNode si = root.putObject("serverinfo_vectors");
        ServerInfoResponseBean s17 = new ServerInfoResponseBean();
        s17.setServerVersion("0.11.0-SNAPSHOT");
        // the members a real server always sends (a port's bean may require them)
        s17.setProtocolCurrent("1.2");
        s17.setProtocolMajor(1);
        s17.setProtocolMinMinor(0);
        s17.setProtocolMaxMinor(2);
        s17.setManifestVersion("1.7");
        s17.setAudience(AUDIENCE);
        si.put("manifest_version_current", "1.7");
        si.put("audience_member", "audience");
        ObjectNode j17 = M.valueToTree(s17);
        j17.remove("fcmTokenCapabilities");
        si.set("manifest_1_7_json", j17);
        si.put("manifest_1_7_expected_audience", AUDIENCE);
        ObjectNode s16 = j17.deepCopy();
        s16.remove("audience");
        s16.put("manifestVersion", "1.6");
        si.set("manifest_1_6_json", s16);
        si.put("manifest_1_6_expected_audience", (String) null);
        si.put("note", "A 1.6 server has no 'audience' member: a port must read it as no audience (null), never as an "
                + "error and never as an empty string.");

        DefaultPrettyPrinter pp = new DefaultPrettyPrinter();
        pp.indentObjectsWith(new DefaultIndenter("  ", "\n"));
        pp.indentArraysWith(new DefaultIndenter("  ", "\n"));
        return M.writer(pp).writeValueAsString(root) + "\n";
    }

    // ==== DR-074 amendment 2: the sealed-ring pair (java_voip_push_key_vectors.json) ====================================

    static final String PUSH_KEY_KEY = "push_key";
    static final String PUSH_SEAL_KEY = "push_seal";
    /** The field prime p = 2^255 - 19 (RFC 7748). */
    static final BigInteger P25519 = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    /** A point of order 8 (the {@code low_order_order8} key of {@code call/push_seal_vectors_v1.json}). */
    static final String ORDER8_HEX = "e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800";

    /**
     * The fixed push key: {@code dev-1} of {@code call/push_seal_vectors_v1.json}, the {@code push_key} of
     * {@code java_fcm_push_key_vectors.json} (row P1). The same install key on both routes, as a real install has.
     */
    static byte[] pushKeyBytes() {
        return CallCrypto.x25519Public(CallCrypto.h("tkm-push/v1/vectors/device/dev-1".getBytes(StandardCharsets.US_ASCII)));
    }

    static String b64(byte[] b) {
        return new String(UrlBase64.encode(b), StandardCharsets.US_ASCII);
    }

    /** {@code u} as 32 little-endian bytes (RFC 7748 §5). */
    static byte[] le(BigInteger u) {
        byte[] be = u.toByteArray();
        byte[] out = new byte[32];
        for (int i = 0; i < 32 && i < be.length; i++) {
            out[i] = be[be.length - 1 - i];
        }
        return out;
    }

    /** {@code OK}, {@code ABSENT}, or the {@code PushSeal.validatePushKey} refusal reason. */
    static String pushKeyCheck(String pushKey) {
        if (pushKey == null) {
            return "ABSENT";
        }
        try {
            PushSeal.validatePushKey(pushKey);
            return "OK";
        } catch (PushSeal.PushSealException ex) {
            return ex.getReason().name();
        }
    }

    private static ObjectNode contentNode(String op, String aud, String vt, String env, String tp, String did,
            String pushKey, String pushSeal) {
        return M.valueToTree(new VoipTokenSignedContentBean(nonce(), op, aud, vt, env, tp, did, pushKey, pushSeal));
    }

    /** A content signed exactly as built, its verdict computed AND checked against the design's (a guard). */
    private static ObjectNode pushCase(ArrayNode out, String name, String desc, String route, String routeOp,
            ObjectNode content, String expected) throws Exception {
        String canon = canonical(content);
        ObjectNode envelope = envelope(content, sign(canon), VOIP_TYPE, CONTENT_KEY);
        String v = verdict(envelope, routeOp, AUDIENCE);
        if (!expected.equals(v)) {
            throw new IllegalStateException(name + ": expected " + expected + ", got " + v);
        }
        ObjectNode c = out.addObject();
        c.put("name", name);
        c.put("desc", desc);
        c.put("route", route);
        JsonNode pk = content.get(PUSH_KEY_KEY);
        c.put("push_key_check", pushKeyCheck(pk == null ? null : pk.asText()));
        c.put("signed_canonical_jcs", canon);
        c.put("signed_canonical_utf8_hex", HexFormat.of().formatHex(canon.getBytes(StandardCharsets.UTF_8)));
        c.put("signature_b64url", envelope.get("signature").asText());
        c.set("envelope_json", envelope);
        c.put("expected", v);
        if ("OK".equals(v)) {
            c.put("push_key_id", VoipTokenRules.pushKeyId(pk.asText()));
            c.put("token_hash", VoipTokenRules.tokenHash(content.get("env").asText(), content.get("tp").asText(),
                    content.get("vt").asText()));
        } else {
            c.put("refused_at", VoipTokenRules.SIGNATURE_ERROR.equals(v) ? "signature" : "content_check");
            c.put("nonce_consumed", false);
        }
        return c;
    }

    static ServerInfoResponseBean serverInfo18(List<String> fcmSuites, List<String> voipSuites) {
        ServerInfoResponseBean s = new ServerInfoResponseBean();
        s.setServerVersion("0.11.0-SNAPSHOT");
        s.setProtocolCurrent("1.2");
        s.setProtocolMajor(1);
        s.setProtocolMinMinor(0);
        s.setProtocolMaxMinor(2);
        // literal on purpose: a frozen 1.8 serverinfo sample the Dart side copies (not the moving MANIFEST_VERSION_CURRENT)
        s.setManifestVersion("1.8");
        s.setAudience(AUDIENCE);
        s.setPushSealSuites(fcmSuites);
        s.setVoipPushSealSuites(voipSuites);
        return s;
    }

    /** The content of {@code java_voip_push_key_vectors.json} (DR-074 amendment 2 §3.1, §3.4, §6). */
    public static String renderPushKey() throws Exception {
        initKey();
        final String reg = ChatServerEndpoints.REGISTER_VOIP_TOKEN;
        final String unreg = ChatServerEndpoints.UNREGISTER_VOIP_TOKEN;
        final String R = VoipTokenRules.OP_REGISTER;
        final String U = VoipTokenRules.OP_UNREGISTER;
        final String SB = VoipTokenRules.ENV_SANDBOX;
        final String PR = VoipTokenRules.ENV_PRODUCTION;
        final String SUITE = PushSeal.SUITE;
        final byte[] pkBytes = pushKeyBytes();
        final String PK = b64(pkBytes);
        final String INV = VoipTokenRules.INVALID_PUSH_KEY;

        ObjectNode root = M.createObjectNode();
        root.put("version", "1.0.0");
        root.put("generated_by", "VoipTokenVectorGenerator.java (renderPushKey)");
        root.put("source", "Messages (Java reference)");
        root.put("decision", "DR-074 amendment 2 (sealed iOS VoIP ring) section 3.1 / 3.4: push_key + push_seal in the "
                + "signed registervoiptoken content, push_key_id in the response, serverinfo.voipPushSealSuites");

        ObjectNode k = root.putObject("constants");
        k.put("endpoint_register", reg);
        k.put("endpoint_unregister", unreg);
        k.put("message_type", VOIP_TYPE);
        k.put("content_key", CONTENT_KEY);
        k.put("push_key_key", PUSH_KEY_KEY);
        k.put("push_seal_key", PUSH_SEAL_KEY);
        k.put("push_key_id_key", "push_key_id");
        k.put("serverinfo_key", "voipPushSealSuites");
        k.put("suite", SUITE);
        k.put("invalid_push_key", INV);
        k.put("server_audience", AUDIENCE);
        k.put("note", "The seven members of java_voip_token_vectors.json, plus push_key (Base64URL with '.' padding, "
                + "32 bytes = 44 chars) and push_seal (the exact ASCII suite id). Both or neither, register only. Both "
                + "are OMITTED from the signed content when null (NON_NULL on each field only; the seven keep their "
                + "explicit null): a seven-member content is byte-identical to java_voip_token_vectors.json. Order of "
                + "the checks, after the signature and every check of the seven: exactly one of the pair "
                + "(INVALID_PUSH_KEY), the pair on unregister (VALIDATION_ERROR), push_seal not the suite "
                + "(INVALID_PUSH_KEY), PushSeal.validatePushKey refuses (INVALID_PUSH_KEY; push_key_check names the "
                + "reason: BAD_ENCODING, BAD_KEY_LENGTH, HIGH_BIT, NON_CANONICAL, LOW_ORDER). No refusal here "
                + "consumes the nonce. push_key_id = lower hex of SHA3-256('tkm-push/v1/kid' || key)[0..8], computed "
                + "by the server, echoed only when stored. A client sends the pair only to a server whose "
                + "serverinfo.voipPushSealSuites lists the suite (NOT pushSealSuites, which is the FCM route's).");

        ObjectNode ident = root.putObject("signer_identity");
        ident.put("mnemonic", String.join(" ", MNEMONIC));
        ident.put("key_index", KEY_INDEX);
        ident.put("signer_public_key", signer);
        root.set("nonce", M.valueToTree(nonce()));
        ObjectNode pkIn = root.putObject("push_key_input");
        pkIn.put("push_key", PK);
        pkIn.put("push_key_hex", HexFormat.of().formatHex(pkBytes));
        pkIn.put("push_key_id", PushSeal.kidHex(pkBytes));
        pkIn.put("source", "dev-1 of call/push_seal_vectors_v1.json = push_key of java_fcm_push_key_vectors.json row P1");

        // ---- accepted ----
        ArrayNode ok = root.putArray("accepted_vectors");
        pushCase(ok, "register_sandbox_sealed", "register_sandbox of java_voip_token_vectors.json plus the pair", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, PK, SUITE), "OK");
        pushCase(ok, "register_production_sealed", "register_production plus the pair", reg, R,
                contentNode(R, AUDIENCE, VT_64, PR, TOPIC, DID, PK, SUITE), "OK");
        pushCase(ok, "register_token_200_sealed", "register_token_200 plus the pair", reg, R,
                contentNode(R, AUDIENCE, VT_200, PR, TOPIC, DID, PK, SUITE), "OK");

        // ---- refused (each signed as built: the refusal is the server's rule, never a broken fixture) ----
        ArrayNode ref = root.putArray("refusal_vectors");
        pushCase(ref, "only_push_key", "push_key without push_seal", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, PK, null), INV);
        pushCase(ref, "only_push_seal", "push_seal without push_key", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, null, SUITE), INV);
        pushCase(ref, "wrong_suite", "push_seal = tkm-push/v2 (not a supported suite)", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, PK, "tkm-push/v2"), INV);
        pushCase(ref, "suite_case_differs", "push_seal = TKM-PUSH/V1: matched exactly, never normalised", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, PK, SUITE.toUpperCase()), INV);
        pushCase(ref, "bad_encoding_std_base64", "the key in java.util.Base64 standard form ('=' padding)", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, java.util.Base64.getEncoder().encodeToString(pkBytes),
                        SUITE), INV);
        pushCase(ref, "bad_encoding_missing_padding", "the '.' padding dropped (43 characters)", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, PK.substring(0, PK.length() - 1), SUITE), INV);
        pushCase(ref, "wrong_length_31", "a key of 31 bytes", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(Arrays.copyOf(pkBytes, 31)), SUITE), INV);
        pushCase(ref, "wrong_length_33", "a key of 33 bytes", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(Arrays.copyOf(pkBytes, 33)), SUITE), INV);
        byte[] hb = pkBytes.clone();
        hb[31] |= (byte) 0x80;
        pushCase(ref, "high_bit_set", "the key with bit 255 set (never masked)", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(hb), SUITE), INV);
        pushCase(ref, "non_canonical_p_plus_9", "u = p + 9 (u >= p: the base point 9 in disguise)", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(le(P25519.add(BigInteger.valueOf(9)))), SUITE), INV);
        pushCase(ref, "non_canonical_p", "u = p (0 in disguise): NON_CANONICAL before LOW_ORDER", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(le(P25519)), SUITE), INV);
        pushCase(ref, "low_order_u0", "u = 0", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(new byte[32]), SUITE), INV);
        pushCase(ref, "low_order_order8", "a point of order 8", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(HexFormat.of().parseHex(ORDER8_HEX)), SUITE), INV);
        pushCase(ref, "pair_on_unregister", "a valid pair on unregistervoiptoken: the pair is for register only", unreg,
                U, contentNode(U, AUDIENCE, VT_64, SB, TOPIC, DID, PK, SUITE), VoipTokenRules.VALIDATION_ERROR);
        // the order of the checks, pinned by the cases where two rules fail at once
        pushCase(ref, "order_seven_first", "an uppercase vt AND a low-order key: the seven's check speaks first", reg, R,
                contentNode(R, AUDIENCE, VT_64.toUpperCase(), SB, TOPIC, DID, b64(new byte[32]), SUITE),
                VoipTokenRules.VALIDATION_ERROR);
        pushCase(ref, "order_aud_first", "another network's aud AND only push_key: AUD_MISMATCH first", reg, R,
                contentNode(R, OTHER_AUDIENCE, VT_64, SB, TOPIC, DID, PK, null), VoipTokenRules.AUD_MISMATCH);
        pushCase(ref, "order_one_of_pair_before_unregister", "only push_key on unregister: both-or-neither first", unreg,
                U, contentNode(U, AUDIENCE, VT_64, SB, TOPIC, DID, PK, null), INV);
        pushCase(ref, "order_unregister_before_suite", "the pair with a wrong suite on unregister: register-only first",
                unreg, U, contentNode(U, AUDIENCE, VT_64, SB, TOPIC, DID, PK, "tkm-push/v2"),
                VoipTokenRules.VALIDATION_ERROR);
        pushCase(ref, "order_suite_before_key", "a wrong suite AND a low-order key: the suite first", reg, R,
                contentNode(R, AUDIENCE, VT_64, SB, TOPIC, DID, b64(new byte[32]), "tkm-push/v2"), INV);

        // ---- what a server WITHOUT the amendment does with an accepted envelope (the client's retry trigger) ----
        ArrayNode old = root.putArray("old_server_vectors");
        for (JsonNode a : ok) {
            ObjectNode env = ((ObjectNode) a.get("envelope_json")).deepCopy();
            ObjectNode content = (ObjectNode) env.get(CONTENT_KEY);
            content.remove(PUSH_KEY_KEY);
            content.remove(PUSH_SEAL_KEY);
            String v = verdict(env, R, AUDIENCE);
            if (!VoipTokenRules.SIGNATURE_ERROR.equals(v)) {
                throw new IllegalStateException("old server view of " + a.get("name").asText() + ": " + v);
            }
            ObjectNode o = old.addObject();
            o.put("name", a.get("name").asText() + "_old_server_view");
            o.put("desc", "the accepted envelope as an older server re-derives it: its bean drops the two unknown "
                    + "keys, so the canonical form lacks them and the signature over the nine fails. Never stored; "
                    + "the nonce is not spent; the client retries ONCE without the pair");
            o.put("of_accepted_vector", a.get("name").asText());
            o.put("rederived_canonical_jcs", canonical(content));
            o.put("expected", v);
        }

        // ---- response ----
        ObjectNode resp = root.putObject("response_vectors");
        resp.put("stored_json", TkmTextUtils.getJacksonMapper().writeValueAsString(
                VoipTokenResponseBean.success("registered", 1_700_000_000_123L, PushSeal.kidHex(pkBytes))));
        resp.put("not_stored_json", TkmTextUtils.getJacksonMapper().writeValueAsString(
                VoipTokenResponseBean.success("registered", 1_700_000_000_123L)));
        resp.put("note", "push_key_id present only when the server stored the key; absent otherwise (never null). "
                + "The answer without it is byte-identical to the answer before the amendment.");

        // ---- serverinfo ----
        ObjectNode si = root.putObject("serverinfo_vectors");
        si.set("fcm_and_voip", M.valueToTree(serverInfo18(List.of(SUITE), List.of(SUITE))));
        si.set("fcm_only", M.valueToTree(serverInfo18(List.of(SUITE), null)));
        si.set("neither", M.valueToTree(serverInfo18(null, null)));
        si.set("voip_empty_list", M.valueToTree(serverInfo18(List.of(SUITE), List.of())));
        si.put("note", "voipPushSealSuites is advertised only when the APNs VoIP sender is ON and the build seals VoIP; "
                + "absent (never [] or null) otherwise. fcm_only is today's TEST/PROD shape: pushSealSuites listed, "
                + "voipPushSealSuites absent, so the client sends NO pair at registervoiptoken. A client keeps the "
                + "member in three states per endpoint: unknown (not read), none, listed.");

        DefaultPrettyPrinter pp = new DefaultPrettyPrinter();
        pp.indentObjectsWith(new DefaultIndenter("  ", "\n"));
        pp.indentArraysWith(new DefaultIndenter("  ", "\n"));
        return M.writer(pp).writeValueAsString(root) + "\n";
    }

    public static void main(String[] args) throws Exception {
        String text = render();
        for (String a : args) {
            Path p = Paths.get(a);
            if (p.getParent() != null) {
                Files.createDirectories(p.getParent());
            }
            Files.writeString(p, text);
            System.out.println("wrote " + p.toAbsolutePath() + " (" + text.length() + " chars)");
        }
    }
}
