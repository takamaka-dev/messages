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
import io.takamaka.messages.chat.core.ChatRefusal;
import io.takamaka.messages.chat.core.ChatRefusalCodes;
import io.takamaka.messages.chat.core.TombstoneResponseBean;
import io.takamaka.messages.utils.ChatCryptoUtils;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DR-078 refusals (DELETION_WIRE_CONTRACT v1.1 §6): codes, keys, the wording rule (§6.2), the {@code TKM-REFUSAL:}
 * format and parser, the typed response, and the purged-message fingerprint.
 */
class ChatRefusalTest {

    static final ObjectMapper M = new ObjectMapper();

    /** §6.1 in full: 12 new + 6 reused + 3 later. */
    @Test
    void everyContractCodeHasItsCamelCaseKey() {
        assertEquals(21, ChatRefusalCodes.all().size());
        assertEquals("chat.refusal.notConversationOwner",
                ChatRefusalCodes.keyOf(ChatRefusalCodes.NOT_CONVERSATION_OWNER));
        assertEquals("chat.refusal.conversationDeleted", ChatRefusalCodes.keyOf(ChatRefusalCodes.CONVERSATION_DELETED));
        assertEquals("chat.refusal.messagePurged", ChatRefusalCodes.keyOf(ChatRefusalCodes.MESSAGE_PURGED));
        assertEquals("chat.refusal.deregistered", ChatRefusalCodes.keyOf(ChatRefusalCodes.DEREGISTERED));
        assertEquals("chat.refusal.rateLimitExceeded", ChatRefusalCodes.keyOf(ChatRefusalCodes.RATE_LIMIT_EXCEEDED));
        assertNull(ChatRefusalCodes.keyOf("no_such_code"));
        for (String code : ChatRefusalCodes.all()) {
            assertTrue(code.matches("^[A-Z]+(_[A-Z]+)*$"), code);
            assertTrue(ChatRefusalCodes.keyOf(code).matches("^chat\\.refusal\\.[a-z]+([A-Z][a-z]+)*$"), code);
        }
        assertEquals(List.of("MEMBER_LEFT", "MEMBER_DEREGISTERED", "MEMBER_REACTIVATED"),
                ChatRefusalCodes.EventType.ALL);
    }

    /**
     * §6.2 wording rule: no code, key or server-written detail constant may contain a substring installed apps
     * classify as a transport / auth error. Checked raw and with separators turned into spaces (so a code such as
     * {@code NOT_REGISTERED} would be caught as «not registered»).
     */
    @Test
    void wordingRule_noCodeKeyOrServerDetailMatchesAnInstalledAppMatcher() {
        List<String> all = new ArrayList<>();
        all.addAll(ChatRefusalCodes.all());
        all.addAll(ChatRefusalCodes.keys().values());
        all.addAll(ChatRefusalCodes.KeyStatus.ALL);
        all.addAll(ChatRefusalCodes.EventType.ALL);
        all.addAll(ChatRefusalCodes.TombstoneReason.ALL);
        all.addAll(ChatRefusalCodes.LeftReason.ALL);
        all.add(ChatRefusalCodes.NOTIFICATION_CONVERSATION_EVENT);
        all.add(ChatRefusal.PREFIX);
        for (String s : all) {
            String spaced = s.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').replace('.', ' ');
            assertFalse(ChatRefusalCodes.violatesWording(s), s);
            assertFalse(ChatRefusalCodes.violatesWording(spaced), spaced);
        }
        // the guard itself bites
        assertTrue(ChatRefusalCodes.violatesWording("User NOT REGISTERED"));
        assertTrue(ChatRefusalCodes.violatesWording("StreamSink is closed"));
        assertTrue(ChatRefusalCodes.violatesWording("Connection reset by peer"));
    }

    @Test
    void format_isPrefixPlusCompactJson_inContractOrder() throws Exception {
        ChatRefusal r = ChatRefusal.of(ChatRefusalCodes.CONVERSATION_DELETED, 1_765_360_000_000L);
        r.setReason(ChatRefusalCodes.TombstoneReason.OWNER_DELETED);
        r.setDeletedAt(1_765_359_000_000L);
        r.setEnvelope("{\"from\":\"x.\"}");
        assertEquals("TKM-REFUSAL:{\"code\":\"CONVERSATION_DELETED\",\"key\":\"chat.refusal.conversationDeleted\","
                + "\"server_time\":1765360000000,\"reason\":\"OWNER_DELETED\",\"deleted_at\":1765359000000,"
                + "\"envelope\":\"{\\\"from\\\":\\\"x.\\\"}\"}", r.format());
        assertEquals(Optional.of(r), ChatRefusal.parse(r.format()));
    }

    @Test
    void parse_rejectsWhatIsNotARefusal() {
        assertTrue(ChatRefusal.parse(null).isEmpty());
        assertTrue(ChatRefusal.parse("not registered").isEmpty(), "legacy free text");
        assertTrue(ChatRefusal.parse("error: TKM-REFUSAL:{\"code\":\"NOT_MEMBER\"}").isEmpty(), "prefix not first");
        assertTrue(ChatRefusal.parse(" TKM-REFUSAL:{\"code\":\"NOT_MEMBER\"}").isEmpty(), "leading space");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:").isEmpty());
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{bad").isEmpty());
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:[\"NOT_MEMBER\"]").isEmpty());
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{\"key\":\"chat.refusal.notMember\"}").isEmpty(), "no code");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{\"code\":\"NOT_MEMBER\"} trailing").isEmpty());
        // tolerant of unknown detail from a newer server
        assertEquals("NOT_MEMBER", ChatRefusal.parse("TKM-REFUSAL:{\"code\":\"NOT_MEMBER\",\"later\":1}")
                .orElseThrow().getCode());
    }

    /** Iris §7.301 L-8 / M-3: every code constant matches the exact code pattern the parser enforces. */
    @Test
    void everyCodeConstant_matchesTheCodePattern() {
        for (String code : ChatRefusalCodes.all()) {
            assertTrue(ChatRefusal.CODE_PATTERN.matcher(code).matches(), code);
            assertTrue(ChatRefusal.parse(ChatRefusal.of(code, 1L).format()).isPresent(), code);
        }
        assertFalse(ChatRefusal.CODE_PATTERN.matcher("A".repeat(41)).matches(), "41 chars");
        assertTrue(ChatRefusal.CODE_PATTERN.matcher("A".repeat(40)).matches(), "40 chars");
        assertFalse(ChatRefusal.CODE_PATTERN.matcher("NOT_MEMBER\n").matches(), "trailing newline");
        assertFalse(ChatRefusal.CODE_PATTERN.matcher("1NOT_MEMBER").matches(), "leading digit");
    }

    /** Iris §7.301 L-8 / M-3: '{' right after the colon; the code exact, untrimmed, uppercase. */
    @Test
    void parse_isStrictOnTheBraceAndTheCode() {
        String body = "{\"code\":\"NOT_MEMBER\",\"key\":\"chat.refusal.notMember\",\"server_time\":1}";
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:" + body).isPresent());
        assertTrue(ChatRefusal.parse("TKM-REFUSAL: " + body).isEmpty(), "space after the colon");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:\n" + body).isEmpty(), "newline after the colon");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{\"code\":\" NOT_MEMBER \"}").isEmpty(), "padded code");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{\"code\":\"not_member\"}").isEmpty(), "lowercase code");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{\"code\":\"NOT-MEMBER\"}").isEmpty(), "dash");
        assertTrue(ChatRefusal.parse("TKM-REFUSAL:{\"code\":42}").isEmpty(), "number");
    }

    /** Agreed with the Dart parser: the text ends exactly at the object's closing brace, no trailing character. */
    @Test
    void parse_refusesAnyTrailingCharacter() {
        String text = ChatRefusal.of(ChatRefusalCodes.NOT_MEMBER, 1L).format();
        assertTrue(ChatRefusal.parse(text).isPresent());
        assertTrue(ChatRefusal.parse(text + "\n").isEmpty(), "trailing newline");
        assertTrue(ChatRefusal.parse(text + " ").isEmpty(), "trailing space");
        assertTrue(ChatRefusal.parse(text + "\r\n").isEmpty(), "trailing CRLF");
        assertTrue(ChatRefusal.parse(text + "\t").isEmpty(), "trailing tab");
        assertTrue(ChatRefusal.parse(text + "}").isEmpty(), "extra brace");
        assertTrue(ChatRefusal.parse(text + " {}").isEmpty(), "a second object");
    }

    @Test
    void tombstoneResponse_successAndFailure() throws Exception {
        TombstoneResponseBean ok = TombstoneResponseBean.ok(10L, 9L, "ab");
        assertEquals("{\"success\":true,\"server_time\":10,\"effective_at\":9,\"envelope_hash\":\"ab\"}",
                M.writeValueAsString(ok));
        ChatRefusal r = ChatRefusal.of(ChatRefusalCodes.NOT_CONVERSATION_OWNER, 10L);
        TombstoneResponseBean ko = TombstoneResponseBean.refused(r);
        assertEquals("{\"success\":false,\"error_code\":\"NOT_CONVERSATION_OWNER\",\"server_time\":10,\"refusal\":"
                + "{\"code\":\"NOT_CONVERSATION_OWNER\",\"key\":\"chat.refusal.notConversationOwner\","
                + "\"server_time\":10}}", M.writeValueAsString(ko));
        assertEquals(ko, M.readValue(M.writeValueAsString(ko), TombstoneResponseBean.class));
    }

    @Test
    void purgedMessageFingerprint_isSha3OfTheSignatureString() throws Exception {
        String sig = "dPFFxjUwiRfLa8pAMqzo1t5A2Behs1I4w7mm2-aa7j82LD8qyqLqn5n3Y32dpjgo2WRQ_uico5mCpSotQwkQCQ..";
        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA3-256").digest(sig.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, ChatCryptoUtils.purgedMessageFingerprint(sig));
        assertTrue(expected.matches("^[0-9a-f]{64}$"));
    }
}
