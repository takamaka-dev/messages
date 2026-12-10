package io.takamaka.messages.chat.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The capability manifest is a CONTRACT with clients, so the two things that break them are pinned here:
 * the field names on the wire, and additivity.
 *
 * <p>Manifest 1.3 adds the DR-025 delete window. A client needs it because the window is
 * operator-configurable: one that hardcodes "2 days" silently drifts the moment it is retuned, offering a
 * delete that can only be rejected or hiding one that would have worked.</p>
 *
 * <p>Manifest 1.4 adds {@code supportedRoutes} — the routes a BUILD actually serves. It exists because a
 * version number cannot describe a partial deployment: a server can serve {@code deletemessage} but not
 * {@code retrievedeletions} (observed on the test VM, 2026-07-30), and without the set a client cannot
 * tell "this build has no such route" from "the call failed" — so it swallows both and a deletion
 * catch-up reports success having asked nobody.</p>
 */
class ServerInfoManifestTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void manifestVersionIsCurrent() {
        // 1.5 adds maxEncryptedContentSizeBytes (§PREVIEW-CONFORMANCE W5).
        // 1.6 adds the nested `profile` limits object (DR-032).
        // 1.7 adds `audience` (DR-074 §5.8).
        // 1.8 adds `fcmTokenCapabilities` (DR-074 amendment 1, A-17).
        // 1.9 adds `serverTime` + `signedTimestamps` (DR-078, DELETION_WIRE_CONTRACT §7).
        assertEquals("1.9", ServerInfoResponseBean.MANIFEST_VERSION_CURRENT,
                "bump this when a field is ADDED — clients gate optional fields on it");
    }

    @Test
    void profileLimitsRoundTripAndAreAbsentWhenTheChannelIsNot() throws Exception {
        ServerInfoResponseBean withoutProfile = new ServerInfoResponseBean();
        String bare = mapper.writeValueAsString(withoutProfile);
        ServerInfoResponseBean bareBack = mapper.readValue(bare, ServerInfoResponseBean.class);
        // A server without the channel advertises no limits. "Absent" must not decode to a bean full of
        // zeros, or a client would clamp every profile write to a 0-byte blob and refuse all of them.
        assertNull(bareBack.getProfile(),
                "a server without the profile channel must advertise no profile limits: " + bare);

        ServerInfoResponseBean bean = new ServerInfoResponseBean();
        bean.setProfile(new io.takamaka.messages.chat.profile.ProfileLimitsBean(
                245760, 256, 4096, 50,
                java.util.List.of("AES_256_GCM"), java.util.List.of("1.0"),
                120, 480, 20, 60));

        String json = mapper.writeValueAsString(bean);
        ServerInfoResponseBean back = mapper.readValue(json, ServerInfoResponseBean.class);
        assertEquals(245760, back.getProfile().getMaxBlobB64Chars());
        assertEquals(50, back.getProfile().getMaxDigestBatch());
        assertEquals(java.util.List.of("AES_256_GCM"), back.getProfile().getAllowedCiphers());
        assertEquals(java.util.List.of("1.0"), back.getProfile().getAllowedBlobVersions());
    }

    @Test
    void encryptedContentCapRoundTripsUnderItsWireName() throws Exception {
        ServerInfoResponseBean bean = new ServerInfoResponseBean();
        bean.setMaxEncryptedContentSizeBytes(1_048_576L);

        String json = mapper.writeValueAsString(bean);
        assertTrue(json.contains("maxEncryptedContentSizeBytes"),
                "the field must appear on the wire — a client cannot pre-check what is not sent: " + json);

        ServerInfoResponseBean back = mapper.readValue(json, ServerInfoResponseBean.class);
        assertEquals(1_048_576L, back.getMaxEncryptedContentSizeBytes());
    }

    @Test
    void olderServerWithoutTheContentCap_parsesAsNotAdvertised() throws Exception {
        // Every client shipped before 2026-08-13 will talk to servers that omit this, and every
        // server shipped before it will talk to clients that expect it. Absent must read as
        // "not advertised", never as an error and never as "the cap is zero".
        String legacy = "{\"serverVersion\":\"0.8.3-SNAPSHOT\",\"manifestVersion\":\"1.4\"}";

        ServerInfoResponseBean bean = mapper.readValue(legacy, ServerInfoResponseBean.class);

        assertEquals(0L, bean.getMaxEncryptedContentSizeBytes(),
                "absent must read as 0 = not advertised");
        assertEquals("1.4", bean.getManifestVersion());
    }

    @Test
    void deleteWindowRoundTripsUnderItsWireName() throws Exception {
        ServerInfoResponseBean bean = new ServerInfoResponseBean();
        bean.setEditDeleteWindowMs(172_800_000L);

        String json = mapper.writeValueAsString(bean);
        assertTrue(json.contains("editDeleteWindowMs"),
                "the field must appear on the wire — a client cannot gate on what is not sent: " + json);

        ServerInfoResponseBean back = mapper.readValue(json, ServerInfoResponseBean.class);
        assertEquals(172_800_000L, back.getEditDeleteWindowMs());
    }

    /**
     * An OLDER server sends no such field. Parsing must yield {@code 0} — the documented "not advertised"
     * signal — rather than failing, because the manifest's whole purpose is that clients keep working across
     * versions. A client seeing 0 simply does not gate and lets the server reject.
     */
    @Test
    void olderServerWithoutTheField_parsesAsNotAdvertised() throws Exception {
        String legacy = "{\"serverVersion\":\"0.8.2\",\"manifestVersion\":\"1.2\","
                + "\"maxAttachmentSizeBytes\":1000000000}";

        ServerInfoResponseBean bean = mapper.readValue(legacy, ServerInfoResponseBean.class);

        assertEquals(0L, bean.getEditDeleteWindowMs(),
                "absent must read as 0 = not advertised, never as an error");
        assertEquals("1.2", bean.getManifestVersion());
    }

    @Test
    void supportedRoutesRoundTripsUnderItsWireName() throws Exception {
        ServerInfoResponseBean bean = new ServerInfoResponseBean();
        bean.setSupportedRoutes(new java.util.TreeSet<>(java.util.List.of("messages", "retrievedeletions")));

        String json = mapper.writeValueAsString(bean);
        assertTrue(json.contains("supportedRoutes"),
                "a client cannot reason about a route set that is not on the wire: " + json);

        ServerInfoResponseBean back = mapper.readValue(json, ServerInfoResponseBean.class);
        assertTrue(back.getSupportedRoutes().contains("retrievedeletions"));
        assertEquals(2, back.getSupportedRoutes().size());
    }

    /**
     * The additivity guarantee that makes the whole manifest safe: an OLD client parsing a NEW manifest
     * must not break, and a NEW client parsing an OLD manifest must see absence rather than a wrong value.
     * Absence of {@code supportedRoutes} means UNKNOWN — never "supports nothing", which would disable
     * working features against every server that predates 1.4.
     */
    @Test
    void anOlderManifestOmittingTheRouteSetParsesAsAbsentNotEmpty() throws Exception {
        String pre14 = "{\"serverVersion\":\"0.8.2\",\"protocolCurrent\":\"1.2\","
                + "\"manifestVersion\":\"1.3\",\"editDeleteWindowMs\":172800000}";

        ServerInfoResponseBean back = mapper.readValue(pre14, ServerInfoResponseBean.class);

        assertEquals(null, back.getSupportedRoutes(),
                "a pre-1.4 server says NOTHING about routes; the client must read that as unknown and try "
                        + "the call, not conclude the route is missing");
        assertEquals(172_800_000L, back.getEditDeleteWindowMs(),
                "and the fields it DOES send must still arrive — additivity cuts both ways");
    }

    @Test
    void anUnknownFutureFieldDoesNotBreakParsing() throws Exception {
        String future = "{\"serverVersion\":\"9.9\",\"manifestVersion\":\"1.9\","
                + "\"somethingNobodyHasImplementedYet\":42}";

        ServerInfoResponseBean back = mapper.readValue(future, ServerInfoResponseBean.class);

        assertEquals("9.9", back.getServerVersion(),
                "manifest growth must never strand an older client — that is what 'additive' buys");
    }

    /** DR-074 amendment 1, A-17: the member travels under its Java name, like {@code supportedRoutes}. */
    @Test
    void fcmTokenCapabilitiesRoundTripsUnderItsWireName() throws Exception {
        ServerInfoResponseBean bean = new ServerInfoResponseBean();
        bean.setManifestVersion(ServerInfoResponseBean.MANIFEST_VERSION_CURRENT);
        bean.setFcmTokenCapabilities(java.util.Set.of(io.takamaka.messages.chat.fcm.FcmCapabilities.CALLS));

        String json = mapper.writeValueAsString(bean);
        assertTrue(json.contains("\"fcmTokenCapabilities\":[\"calls\"]"), json);

        ServerInfoResponseBean back = mapper.readValue(json, ServerInfoResponseBean.class);
        assertEquals(java.util.Set.of("calls"), back.getFcmTokenCapabilities());
        assertEquals(ServerInfoResponseBean.MANIFEST_VERSION_CURRENT, back.getManifestVersion());
    }

    /** A 1.7 server says nothing about {@code cap}: absent reads as null (= send no cap), never as an error. */
    @Test
    void anOlderManifestWithoutFcmTokenCapabilitiesParsesAsAbsent() throws Exception {
        String pre18 = "{\"serverVersion\":\"0.11.0\",\"manifestVersion\":\"1.7\",\"audience\":\"rschat:rig1\"}";

        ServerInfoResponseBean back = mapper.readValue(pre18, ServerInfoResponseBean.class);

        assertNull(back.getFcmTokenCapabilities(), "a pre-1.8 server stores no cap: the client must send none");
        assertEquals("rschat:rig1", back.getAudience());
    }

    /**
     * DR-074 amendment 2 §3.4: a 1.8 manifest of today (TEST/PROD: {@code pushSealSuites} listed, no
     * {@code voipPushSealSuites}) parses with the VoIP member absent = «none»: the client sends no pair at
     * {@code registervoiptoken}.
     */
    @Test
    void aManifestWithoutVoipPushSealSuites_parsesAsAbsent() throws Exception {
        String today = "{\"serverVersion\":\"0.11.0\",\"manifestVersion\":\"1.8\",\"audience\":\"rschat:rig1\","
                + "\"fcmTokenCapabilities\":[\"calls\"],\"pushSealSuites\":[\"tkm-push/v1\"]}";

        ServerInfoResponseBean back = mapper.readValue(today, ServerInfoResponseBean.class);

        assertNull(back.getVoipPushSealSuites(), "the FCM suite list says nothing about the VoIP route");
        assertEquals(java.util.List.of("tkm-push/v1"), back.getPushSealSuites());
    }

    /** Absent member ⇒ the serialised manifest is byte-identical to the one before the member existed. */
    @Test
    void voipPushSealSuites_nullOrEmpty_isOmitted_soTheManifestIsUnchanged() throws Exception {
        java.util.Set<String> routes = new java.util.TreeSet<>(java.util.List.of("messages", "registervoiptoken"));
        ServerInfoResponseBean viaOld17 = new ServerInfoResponseBean("0.11.0", "1.2", 1, 0, 2, "1.8", 1L, 2L, 3, 4, 5L,
                routes, 6L, null, "rschat:rig1", java.util.Set.of("calls"), java.util.List.of("tkm-push/v1"));
        ServerInfoResponseBean viaOld16 = new ServerInfoResponseBean("0.11.0", "1.2", 1, 0, 2, "1.8", 1L, 2L, 3, 4, 5L,
                routes, 6L, null, "rschat:rig1", java.util.Set.of("calls"));
        String json17 = mapper.writeValueAsString(viaOld17);
        // today's wire form, spelled out: every member in declaration order, no voipPushSealSuites
        assertEquals("{\"serverVersion\":\"0.11.0\",\"protocolCurrent\":\"1.2\",\"protocolMajor\":1,"
                + "\"protocolMinMinor\":0,\"protocolMaxMinor\":2,\"manifestVersion\":\"1.8\",\"maxFramePayloadLength\":1,"
                + "\"maxAttachmentSizeBytes\":2,\"messageBurst\":3,\"messagePerMinute\":4,\"editDeleteWindowMs\":5,"
                + "\"supportedRoutes\":[\"messages\",\"registervoiptoken\"],\"maxEncryptedContentSizeBytes\":6,"
                + "\"profile\":null,\"audience\":\"rschat:rig1\",\"fcmTokenCapabilities\":[\"calls\"],"
                + "\"pushSealSuites\":[\"tkm-push/v1\"]}", json17);
        assertNull(viaOld17.getVoipPushSealSuites());
        assertNull(viaOld16.getVoipPushSealSuites());
        assertNull(viaOld16.getPushSealSuites());
        viaOld17.setVoipPushSealSuites(java.util.List.of());
        assertEquals(json17, mapper.writeValueAsString(viaOld17), "an empty list is omitted too, never []");
    }

    @Test
    void voipPushSealSuitesRoundTripsUnderItsWireName() throws Exception {
        ServerInfoResponseBean bean = new ServerInfoResponseBean();
        bean.setManifestVersion(ServerInfoResponseBean.MANIFEST_VERSION_CURRENT);
        bean.setVoipPushSealSuites(java.util.List.of("tkm-push/v1"));

        String json = mapper.writeValueAsString(bean);
        assertTrue(json.contains("\"voipPushSealSuites\":[\"tkm-push/v1\"]"), json);
        assertTrue(!json.contains("\"pushSealSuites\""), "the FCM member stays absent: " + json);

        ServerInfoResponseBean back = mapper.readValue(json, ServerInfoResponseBean.class);
        assertEquals(java.util.List.of("tkm-push/v1"), back.getVoipPushSealSuites());
        assertNull(back.getPushSealSuites());
    }
}
