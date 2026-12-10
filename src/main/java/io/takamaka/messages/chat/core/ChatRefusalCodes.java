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
package io.takamaka.messages.chat.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The refusal codes of DR-078 (DELETION_WIRE_CONTRACT v1.1 §6.1), their localization keys, and the other wire
 * constants of the contract (key-status states, conversation event types, tombstone reasons).
 *
 * <p>New codes are UPPERCASE (P-12); the existing lowercase wire values of older routes are unchanged and are not
 * listed here. Every code has the localization key {@code chat.refusal.<camelCase>} (e.g.
 * {@code NOT_CONVERSATION_OWNER} &rarr; {@code chat.refusal.notConversationOwner}).</p>
 *
 * <p><b>Wording rule (§6.2).</b> No code, key or server-written detail string may contain, case-insensitive, any
 * of {@link #FORBIDDEN_WORDING}: installed apps classify error text by substring (the wallet re-registers on «not
 * registered»; tkmChat maps the others to network/auth classes). {@link #violatesWording(String)} is the check; a unit
 * test runs every code and key through it.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
public final class ChatRefusalCodes {

    /** Prefix of every localization key. */
    public static final String KEY_PREFIX = "chat.refusal.";

    // ---- §6.1 new codes ---------------------------------------------------------------------------------------
    /** Every signed route of a deregistered identity (incl. {@code registeruser}). Detail: since, deregistration_hash. */
    public static final String DEREGISTERED = "DEREGISTERED";
    /** {@code reactivateuser} on an identity that is not deregistered. */
    public static final String NOT_DEREGISTERED = "NOT_DEREGISTERED";
    /** {@code reactivateuser} naming another tombstone. Detail: deregistration_hash, since (the current one). */
    public static final String REACTIVATION_MISMATCH = "REACTIVATION_MISMATCH";
    /** {@code createconversation} with a deregistered member. Detail: members. */
    public static final String MEMBER_DEREGISTERED = "MEMBER_DEREGISTERED";
    /** {@code messages} with no other active member. Detail: members, reasons. */
    public static final String MEMBER_LEFT = "MEMBER_LEFT";
    /** New routes; {@code messages} when the author is not an active member. */
    public static final String NOT_MEMBER = "NOT_MEMBER";
    /** {@code leaveconversation} after a leave. Detail: since. */
    public static final String ALREADY_LEFT = "ALREADY_LEFT";
    /** {@code deleteconversation} by a non-owner. */
    public static final String NOT_CONVERSATION_OWNER = "NOT_CONVERSATION_OWNER";
    /** Every route naming a tombstoned hash. Detail: reason, deleted_at, envelope. */
    public static final String CONVERSATION_DELETED = "CONVERSATION_DELETED";
    /** {@code ts} outside the window. Detail: server_time. */
    public static final String STALE_TIMESTAMP = "STALE_TIMESTAMP";
    /** New routes without {@code ts} (stage 3: all). Detail: server_time. */
    public static final String TIMESTAMP_REQUIRED = "TIMESTAMP_REQUIRED";
    /** A resubmitted message that was purged (operator ruling 2026-12-10). No detail. */
    public static final String MESSAGE_PURGED = "MESSAGE_PURGED";

    // ---- §6.1 reused codes ------------------------------------------------------------------------------------
    public static final String NONCE_INVALID = "NONCE_INVALID";
    public static final String SIGNATURE_ERROR = "SIGNATURE_ERROR";
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";
    public static final String AUD_MISMATCH = "AUD_MISMATCH";
    public static final String RATE_LIMIT_EXCEEDED = "RATE_LIMIT_EXCEEDED";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    // ---- §6.1 later (plan §3.5 / §3.6) ------------------------------------------------------------------------
    public static final String MEMBER_INACTIVE = "MEMBER_INACTIVE";
    public static final String INACTIVE = "INACTIVE";
    public static final String CONVERSATION_EXPIRED = "CONVERSATION_EXPIRED";

    /**
     * The §6.2 wording rule: substrings (case-insensitive) no code, key or server-written detail may contain.
     */
    public static final List<String> FORBIDDEN_WORDING = List.of(
            "not registered", "connection", "socket", "network", "timeout", "wallet", "password",
            "authentication", "websocket", "not connected", "streamsink is closed", "connection reset");

    /**
     * The {@code notification_type} of the live notice of a leave or deregistration (§4.4): stream only, never an
     * FCM or VoIP push, never {@code CALL_…}. New clients react by calling {@code retrieveconversationevents}.
     */
    public static final String NOTIFICATION_CONVERSATION_EVENT = "CONVERSATION_EVENT";

    private static final Map<String, String> KEYS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        for (String code : List.of(
                DEREGISTERED, NOT_DEREGISTERED, REACTIVATION_MISMATCH, MEMBER_DEREGISTERED, MEMBER_LEFT, NOT_MEMBER,
                ALREADY_LEFT, NOT_CONVERSATION_OWNER, CONVERSATION_DELETED, STALE_TIMESTAMP, TIMESTAMP_REQUIRED,
                MESSAGE_PURGED,
                NONCE_INVALID, SIGNATURE_ERROR, VALIDATION_ERROR, AUD_MISMATCH, RATE_LIMIT_EXCEEDED, INTERNAL_ERROR,
                MEMBER_INACTIVE, INACTIVE, CONVERSATION_EXPIRED)) {
            m.put(code, KEY_PREFIX + camel(code));
        }
        KEYS = Collections.unmodifiableMap(m);
    }

    /** Key-status states of {@code KeyStatusBean.state} (§3.3). */
    public static final class KeyStatus {

        public static final String REGISTERED = "REGISTERED";
        public static final String DEREGISTERED = "DEREGISTERED";
        /** Later (plan §3.6). */
        public static final String INACTIVE = "INACTIVE";
        /** No row for the address. */
        public static final String UNKNOWN = "UNKNOWN";
        public static final List<String> ALL = List.of(REGISTERED, DEREGISTERED, INACTIVE, UNKNOWN);

        private KeyStatus() {
        }
    }

    /** Event types of {@code ConversationEventBean.event_type} (§4.4). */
    public static final class EventType {

        /** The envelope is the member's {@code LEAVE_CONVERSATION}. */
        public static final String MEMBER_LEFT = "MEMBER_LEFT";
        /** The envelope is the member's account-wide {@code DEREGISTER_USER}. */
        public static final String MEMBER_DEREGISTERED = "MEMBER_DEREGISTERED";
        /** The envelope is the member's {@code REACTIVATE_USER} (operator ruling 2026-12-10). */
        public static final String MEMBER_REACTIVATED = "MEMBER_REACTIVATED";
        public static final List<String> ALL = List.of(MEMBER_LEFT, MEMBER_DEREGISTERED, MEMBER_REACTIVATED);

        private EventType() {
        }
    }

    /** Reasons of a conversation tombstone ({@code ChatRefusal.reason} with {@code CONVERSATION_DELETED}, §4.3). */
    public static final class TombstoneReason {

        /** The owner's signed {@code DELETE_CONVERSATION}; the refusal carries its envelope. */
        public static final String OWNER_DELETED = "OWNER_DELETED";
        /** Every member left (R-D automatic delete); no envelope. */
        public static final String ALL_LEFT = "ALL_LEFT";
        /** Later (plan §3.5); no envelope. */
        public static final String EXPIRED = "EXPIRED";
        public static final List<String> ALL = List.of(OWNER_DELETED, ALL_LEFT, EXPIRED);

        private TombstoneReason() {
        }
    }

    /** Reasons of a membership tombstone ({@code left_reason}; {@code ChatRefusal.reasons} with MEMBER_LEFT, §4.2). */
    public static final class LeftReason {

        public static final String LEFT = "LEFT";
        public static final String DEREGISTERED = "DEREGISTERED";
        public static final List<String> ALL = List.of(LEFT, DEREGISTERED);

        private LeftReason() {
        }
    }

    /**
     * Every §6.1 code (new, reused, later), in contract order.
     *
     * @return an unmodifiable list
     */
    public static List<String> all() {
        return List.copyOf(KEYS.keySet());
    }

    /**
     * The localization key of a code.
     *
     * @param code a §6.1 code
     * @return {@code chat.refusal.<camelCase>}, or {@code null} for a code this build does not know
     */
    public static String keyOf(String code) {
        return code == null ? null : KEYS.get(code);
    }

    /**
     * Code → key, in contract order.
     *
     * @return an unmodifiable map
     */
    public static Map<String, String> keys() {
        return KEYS;
    }

    /**
     * The §6.2 wording check.
     *
     * @param text a code, key or server-written detail string
     * @return {@code true} when the text contains a forbidden substring (case-insensitive)
     */
    public static boolean violatesWording(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String w : FORBIDDEN_WORDING) {
            if (lower.contains(w)) {
                return true;
            }
        }
        return false;
    }

    static String camel(String upperSnake) {
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : upperSnake.toLowerCase(Locale.ROOT).toCharArray()) {
            if (c == '_') {
                up = true;
            } else {
                sb.append(up ? Character.toUpperCase(c) : c);
                up = false;
            }
        }
        return sb.toString();
    }

    private ChatRefusalCodes() {
    }
}
