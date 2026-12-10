/*
 * Copyright 2024 AiliA SA.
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
package io.takamaka.messages.utils;

/**
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
public enum CHAT_MESSAGE_TYPES {
    REGISTER_USER_SIGNED_REQUEST,
    REQUEST_USER_KEYS,
    TOPIC_CREATION,
    TOPIC_MESSAGE,
    TOPIC_MESSAGE_MEDIA,
    NOTIFICATION_REQUEST,
    RETRIEVE_CONVERSATION,
    RETRIEVE_MESSAGE_FROM_CONVERSATION_LAST_N,
    RETRIEVE_MESSAGE_FROM_CONVERSATION_BY_SIGNATURE,
    SIGNED_TIMESTAMP,
    DOWNLOAD_REQUEST,
    RETRIEVE_ALL_CONVERSATIONS,
    UPLOAD_REQUEST,
    FILE_ATTACHMENT,
    SET_USER_OPTION,
    RESET_USER_OPTIONS,
    GET_USER_OPTIONS,
    GET_USER_OPTION_PEER,
    /**
     * Read receipt envelope message_type. The SAME literal also serves as the
     * PBKDF2 scope / domain-separating salt for the encrypted watermark
     * (READ_RECEIPT_DESIGN.md §12.3) — one constant, two coinciding roles.
     */
    READ_RECEIPT,
    /** {@code retrievereadreceipts} signed subscribe message_type (D10). */
    RETRIEVE_READ_RECEIPTS,
    /** Signed typing subscribe envelope (the ONLY signed typing call; emits are plain). */
    TYPING_SUBSCRIBE,
    /**
     * Signed server-side "delete for everyone" command (DR-025). Tombstones the
     * target message + purges its owner-listed attachment blobs; the envelope is
     * stored verbatim as the deletion-log tombstone (client-re-verifiable).
     */
    DELETE_MESSAGE,
    RETRIEVE_DELETIONS,
    /**
     * FCM push-notification token registration envelope. The SAME literal is
     * used for both {@code registerfcmtoken} and {@code unregisterfcmtoken}
     * (the client sends this type for both). Must match the Flutter client
     * constant {@code ChatServerEndpoints.fcmTokenRegistration}.
     */
    FCM_TOKEN_REGISTRATION,
    /**
     * DR-074: the envelope of {@code registervoiptoken} and {@code unregistervoiptoken} (the PushKit token of an iOS
     * install). One literal for both routes: the operation is the signed {@code op} inside the content. Its own
     * verifier case reads {@code voip_token_signed_content} only.
     */
    VOIP_TOKEN_REGISTRATION,
    // ===== User profile channel (USER_PROFILE_DESIGN.md D4, DR-032) =====
    // Each arm below needs THREE things to work, and a missing one fails at a
    // different layer: this enum value, a ChatCryptoUtils.verifySignedMessage
    // switch arm, and a ChatUtils.fromJsonTo<Bean> parser.
    /**
     * {@code setuserprofile} envelope: the sealed card plus its grants, under a
     * server-issued nonce whose ISSUE TIME orders competing writes (D5).
     */
    SET_USER_PROFILE,
    /**
     * {@code putprofilegrants} envelope: republish grants for an existing epoch
     * without rewriting the blob.
     */
    PUT_PROFILE_GRANTS,
    /**
     * {@code clearuserprofile} envelope: the D6 tombstone — the row survives so
     * a straggler cannot resurrect the profile.
     */
    CLEAR_USER_PROFILE,
    /**
     * {@code getuserprofile} self-read envelope (signed, nonce-free).
     */
    GET_USER_PROFILE,
    /**
     * {@code getuserprofilepeer} peer-read envelope (signed, nonce-free).
     */
    GET_USER_PROFILE_PEER,
    /**
     * {@code getprofiledigests} batch-read envelope (signed, nonce-free).
     */
    GET_PROFILE_DIGESTS,
    // ===== Storage quota (rschat 0.9.1, QUOTA-1) — same three-things rule as above =====
    /**
     * {@code getstoragequota} self-read envelope (signed, nonce-free): the signer asks for its
     * own live quota status.
     */
    GET_STORAGE_QUOTA,
    /**
     * {@code withdrawattachment} envelope (DR-037): the owner stops hosting its own blobs.
     */
    WITHDRAW_ATTACHMENT,
    // ===== History read BACKWARDS (F277, rschat P3/P4/P5 2026-09-24) =====
    /**
     * {@code retrieveallmessages} "load older" / restore backfill: the page of
     * {@code number_of_messages} messages OLDER than {@code last_message_signature},
     * NEWEST FIRST, keyset on the server's {@code (message_timestamp, message_signature)}.
     * Same request bean ({@link io.takamaka.messages.chat.message.RetrieveMessageRequestBean})
     * and same signed payload as {@link #RETRIEVE_MESSAGE_FROM_CONVERSATION_BY_SIGNATURE};
     * only this {@code message_type} differs, so no new JSON key exists. To page on, send the
     * signature of the LAST (oldest) row of the previous page. Only an EMPTY page means the start
     * of the conversation: the server also caps a page in BYTES (rschat F281), so a non-empty page
     * can be shorter than asked while older messages exist. Appended last so no existing ordinal moves.
     */
    RETRIEVE_MESSAGE_FROM_CONVERSATION_BEFORE_SIGNATURE,
    // ===== Deletion, leave and deregistration (DR-078, DELETION_WIRE_CONTRACT v1.1 §2.4; protocol 1.3) =====
    // Appended last so no existing ordinal moves. Each needs its ChatCryptoUtils.verifySignedMessage arm.
    // The signature covers JCS(pl) only; every pl carries a REQUIRED signed ts (R-E stage 1) and an optional aud.
    /** {@code deregisteruser}: the identity deletes its account on this server; the envelope is the tombstone. */
    DEREGISTER_USER,
    /** {@code reactivateuser}: consent to come back, naming the LATEST deregistration envelope hash (R-A). */
    REACTIVATE_USER,
    /** {@code requestkeystatus}: a signed read of the account state of 1..50 addresses (no nonce). */
    REQUEST_KEY_STATUS,
    /** {@code leaveconversation}: any active member leaves; its own rows are purged (R-B). */
    LEAVE_CONVERSATION,
    /** {@code deleteconversation}: the owner (creator) deletes the whole conversation (R-C). */
    DELETE_CONVERSATION,
    /** {@code retrieveconversationevents}: catch-up of signed membership events since a cursor (no nonce). */
    RETRIEVE_CONVERSATION_EVENTS

}
