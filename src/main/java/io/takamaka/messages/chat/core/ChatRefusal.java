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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.util.List;
import java.util.Optional;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A structured refusal (DR-078, DELETION_WIRE_CONTRACT v1.1 §6.2).
 *
 * <p><b>On existing routes</b> it travels as the ERROR frame message {@code TKM-REFUSAL:} + one compact JSON object,
 * e.g. {@code TKM-REFUSAL:{"code":"CONVERSATION_DELETED","key":"chat.refusal.conversationDeleted",
 * "server_time":1765360000000,"reason":"OWNER_DELETED","deleted_at":1765359000000,"envelope":"{…}"}} ({@link #format()},
 * {@link #parse(String)}). A message without the prefix is a legacy free-text error. <b>On the new routes</b> the same
 * object is {@code TombstoneResponseBean.refusal}.</p>
 *
 * <p>Keys: {@code code} (required), {@code key} (localization key, required), {@code server_time} (required), then
 * the §6.1 detail ({@code since}, {@code deregistration_hash}, {@code members}, {@code reasons}, {@code reason},
 * {@code deleted_at}, {@code envelope}), all optional, {@code NON_NULL}. Unknown keys are ignored (a newer server may
 * add detail). Unsigned: a client verifies any {@code envelope} it carries before acting on it.</p>
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonPropertyOrder({"code", "key", "server_time", "since", "deregistration_hash", "members", "reasons", "reason",
    "deleted_at", "envelope"})
public class ChatRefusal {

    /** The ERROR-frame prefix. The text must START with it, followed at once by {@code '{'}, to be a refusal. */
    public static final String PREFIX = "TKM-REFUSAL:";

    /**
     * The only accepted form of {@code code}, matched exactly (no trimming): an uppercase letter, then up to 39
     * uppercase letters, digits or underscores. Every {@link ChatRefusalCodes} constant matches it.
     */
    public static final java.util.regex.Pattern CODE_PATTERN = java.util.regex.Pattern.compile("^[A-Z][A-Z0-9_]{0,39}$");

    /**
     * This class's own mapper: compact, tolerant of unknown keys, strict on trailing tokens, independent of the
     * {@code TkmTextUtils} mapper (strict on unknown keys by default) and of how callers configure their copies.
     */
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(SerializationFeature.INDENT_OUTPUT, false)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);

    /** §6.1 code, uppercase ({@link ChatRefusalCodes}). Required. */
    @JsonProperty("code")
    private String code;

    /** Localization key, {@code chat.refusal.<camelCase>} ({@link ChatRefusalCodes#keyOf(String)}). Required. */
    @JsonProperty("key")
    private String key;

    /** The server clock when refusing, ms since the epoch (clock correction, §7). Required. */
    @JsonProperty("server_time")
    private Long serverTime;

    /** DEREGISTERED, REACTIVATION_MISMATCH, ALREADY_LEFT: the time of the current state. */
    @JsonProperty("since")
    private Long since;

    /** DEREGISTERED, REACTIVATION_MISMATCH: the current deregistration envelope hash. */
    @JsonProperty("deregistration_hash")
    private String deregistrationHash;

    /** MEMBER_DEREGISTERED, MEMBER_LEFT: the members concerned. */
    @JsonProperty("members")
    private List<String> members;

    /** MEMBER_LEFT: one {@link ChatRefusalCodes.LeftReason} per member, same order. */
    @JsonProperty("reasons")
    private List<String> reasons;

    /** CONVERSATION_DELETED: a {@link ChatRefusalCodes.TombstoneReason}. */
    @JsonProperty("reason")
    private String reason;

    /** CONVERSATION_DELETED: the deletion time. */
    @JsonProperty("deleted_at")
    private Long deletedAt;

    /** CONVERSATION_DELETED with OWNER_DELETED: the owner's signed envelope, verbatim JSON. */
    @JsonProperty("envelope")
    private String envelope;

    /**
     * A refusal with its code, its localization key and the server time; the detail is set afterwards.
     *
     * @param code a §6.1 code
     * @param serverTime the server clock, ms since the epoch
     * @return the refusal ({@code key} is {@code null} for a code this build does not know)
     */
    public static ChatRefusal of(String code, long serverTime) {
        ChatRefusal r = new ChatRefusal();
        r.setCode(code);
        r.setKey(ChatRefusalCodes.keyOf(code));
        r.setServerTime(serverTime);
        return r;
    }

    /**
     * The compact JSON object, without the prefix (the {@code TombstoneResponseBean.refusal} form).
     *
     * @return the JSON text
     */
    public String toJson() {
        try {
            return MAPPER.writeValueAsString(this);
        } catch (JsonProcessingException ex) {
            // strings, longs and lists of strings only: cannot happen
            throw new IllegalStateException(ex);
        }
    }

    /**
     * The ERROR-frame message: {@link #PREFIX} + the compact JSON object.
     *
     * @return {@code TKM-REFUSAL:{…}}
     */
    public String format() {
        return PREFIX + toJson();
    }

    /**
     * Parse an ERROR-frame message.
     *
     * @param errorText the error message as received; may be {@code null}
     * <p>Strict, the same rule on the Java and Dart sides (Iris §7.301 L-8 / M-3): the text must start with
     * {@link #PREFIX} immediately followed by {@code '{'} (no whitespace in between, although a JSON parser would
     * tolerate it), what follows must be exactly one JSON object ending the text (no trailing character at all, not
     * even whitespace or a newline), and {@code code} must match {@link #CODE_PATTERN} exactly, untrimmed.</p>
     *
     * @return the refusal, or empty when the text is not a refusal by that rule (e.g. a legacy free-text error)
     */
    public static Optional<ChatRefusal> parse(String errorText) {
        if (errorText == null || !errorText.startsWith(PREFIX)
                || errorText.length() == PREFIX.length() || errorText.charAt(PREFIX.length()) != '{'
                // nothing after the object, not even whitespace (FAIL_ON_TRAILING_TOKENS tolerates trailing
                // whitespace): the last character is '}' and, with trailing tokens refused, the object is the whole rest
                || errorText.charAt(errorText.length() - 1) != '}') {
            return Optional.empty();
        }
        try {
            JsonNode node = MAPPER.readTree(errorText.substring(PREFIX.length()));
            if (node == null || !node.isObject()) {
                return Optional.empty();
            }
            ChatRefusal r = MAPPER.treeToValue(node, ChatRefusal.class);
            if (r.getCode() == null || !CODE_PATTERN.matcher(r.getCode()).matches()) {
                return Optional.empty();
            }
            return Optional.of(r);
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
