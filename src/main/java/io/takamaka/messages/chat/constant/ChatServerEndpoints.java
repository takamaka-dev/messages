/*
 * Copyright 2025 AiliA SA.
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
package io.takamaka.messages.chat.constant;

/**
 *
 * @author Giovanni Antino giovanni.antino@takamaka.io
 */
/**
 * Defines the relative endpoint paths for the chat server API. This class
 * provides constant string values for various API endpoints, making it easier
 * to manage and refer to them throughout the application.
 */
public class ChatServerEndpoints {

    /**
     * The relative path for the nonce endpoint, used for nonce challenge
     * retrival.
     */
    public static final String NONCE = "nonce";

    /**
     * The relative path for the signed "delete for everyone" command (DR-025).
     * Request-response, signed envelope: tombstones the target message + purges
     * the owner-listed attachment blobs + fans out the delete.
     */
    public static final String DELETE_MESSAGE = "deletemessage";

    /**
     * DR-025 catch-up: replay the owner-signed delete envelopes recorded for a conversation since a cursor,
     * so a member who was offline during the live fan-out can verify and apply the deletes it missed.
     */
    public static final String RETRIEVE_DELETIONS = "retrievedeletions";

    // ---- Deletion, leave and deregistration (DR-078, DELETION_WIRE_CONTRACT v1.1 §2.4; protocol 1.3) -------------
    // Route = the message_type lowercased without separators. Writes answer a TombstoneResponseBean; refusals are
    // uppercase error_code values (ChatRefusalCodes) with the ChatRefusal detail in TombstoneResponseBean.refusal.

    /**
     * Request-response: the signer deregisters its identity on this server (contract §3.1). Signed, nonce, ts.
     */
    public static final String DEREGISTER_USER = "deregisteruser";

    /**
     * Request-response: the signer reactivates a deregistered identity, naming the latest deregistration envelope
     * hash (contract §3.2). Signed, nonce, ts. Contract v1.4: one call, the registration travels inside the signed pl.
     */
    public static final String REACTIVATE_USER = "reactivateuser";

    /**
     * Request-stream: one {@code KeyStatusBean} per requested address, in request order (contract §3.3). Signed, ts,
     * no nonce.
     */
    public static final String REQUEST_KEY_STATUS = "requestkeystatus";

    /**
     * Request-response: an active member leaves a conversation; its own rows there are purged and a membership
     * tombstone is kept (contract §4.1). Signed, nonce, ts.
     */
    public static final String LEAVE_CONVERSATION = "leaveconversation";

    /**
     * Request-response: the conversation owner (creator) deletes the whole conversation; a conversation tombstone is
     * kept (contract §4.3). Signed, nonce, ts.
     */
    public static final String DELETE_CONVERSATION = "deleteconversation";

    /**
     * Request-stream: the signed membership events ({@code MEMBER_LEFT}, {@code MEMBER_DEREGISTERED}) of a
     * conversation since a server-time cursor (contract §4.4). Signed, ts, no nonce.
     */
    public static final String RETRIEVE_CONVERSATION_EVENTS = "retrieveconversationevents";

    /**
     * The relative path for the user encryption/decryption keys registration
     * endpoint.
     */
    public static final String REGISTER_USER = "registeruser";

    /**
     * The relative path for requesting user public encryption/decryption keys.
     */
    public static final String REQUEST_KEYS = "requestkeys";

    /**
     * The relative path for submit a new conversation bean.
     */
    public static final String CREATE_CONVERSATION = "createconversation";

    /**
     * The relative path for sending or receiving notifications.
     */
    public static final String NOTIFICATION = "notification";

    /**
     * The relative path for retrieving notification history.
     */
    public static final String NOTIFICATION_HISTORY = "notificationhistory";

    /**
     * The relative path for retrieving all conversations hashes for a user.
     */
    public static final String RETRIEVE_ALL_CONVERSATIONS = "retrieveallconversations";

    /**
     * The relative path for retrieving a specific conversation key bean.
     */
    public static final String RETRIEVE_CONVERSATION = "retrieveconversation";
    public static final String RETRIEVE_MESSAGES = "retrievemessages";
    public static final String RETRIEVE_ALL_MESSAGES = "retrieveallmessages";
    public static final String SUBMIT_MESSAGE = "messages";
    public static final String SUBMIT_ATTACHMENT = "submitattachment";
    public static final String RETRIEVE_ATTACHMENT = "retrieveattachment";

    /**
     * The relative path for registering an FCM token for push notifications.
     * Requires a signed request with the FCM token and device information.
     */
    public static final String REGISTER_FCM_TOKEN = "registerfcmtoken";

    /**
     * The relative path for unregistering an FCM token.
     * Used when logging out or disabling push notifications.
     */
    public static final String UNREGISTER_FCM_TOKEN = "unregisterfcmtoken";

    /**
     * The relative path for permanently deleting this device's FCM token.
     *
     * <p>Unlike {@link #UNREGISTER_FCM_TOKEN}, which only flips {@code is_active}
     * and leaves the row in place until the stale-token sweep collects it, this
     * removes the row. Because the token hash is the table's sole primary key, a
     * lingering deactivated row blocks any later registration of the same device
     * token under a different identity — so a client that cycles identities on
     * one device should delete, not unregister.</p>
     *
     * <p>Signed envelope (message type {@code FCM_TOKEN_REGISTRATION}, same signed
     * content as registration) plus a server-issued nonce, which this route
     * consumes: each delete envelope is single-use.</p>
     */
    public static final String DELETE_FCM_TOKEN = "deletefcmtoken";

    /**
     * The relative path for permanently deleting every FCM token registered by
     * the signing identity — "stop pushing to all my devices".
     *
     * <p>Scoped to the envelope's {@code from} key, so an identity can only ever
     * clear its own rows. The signed content is the registration content bean;
     * its {@code fcm_token} is not used to select rows and may be blank, since a
     * caller wanting to log out everywhere need not hold a live device token.</p>
     *
     * <p>Signed envelope plus a server-issued nonce, which this route consumes.</p>
     */
    public static final String DELETE_ALL_FCM_TOKENS = "deleteallfcmtokens";

    /**
     * DR-074: registers the PushKit (VoIP) token of one iOS install for the signing identity. Request-response;
     * envelope {@code VOIP_TOKEN_REGISTRATION} with {@code op = register}; the server-issued nonce is consumed.
     * Answers {@code VoipTokenResponseBean}; {@code VOIP_DISABLED} when the server's APNs sender is off (never a
     * success that stores nothing).
     */
    public static final String REGISTER_VOIP_TOKEN = "registervoiptoken";

    /**
     * DR-074: hard-deletes the signing identity's row for one PushKit token. Same envelope with
     * {@code op = unregister}. Idempotent. Works whatever the state of the calls switch and of the APNs switch: a
     * row is always removable by the identity that owns it.
     */
    public static final String UNREGISTER_VOIP_TOKEN = "unregistervoiptoken";

    /**
     * The relative path for the server capabilities endpoint. Public and
     * unauthenticated (no nonce, no signature): returns the server build
     * version and the supported wire-protocol range so clients can negotiate
     * compatibility before signing any request.
     */
    public static final String SERVER_INFO = "serverinfo";

    /**
     * Public, unauthenticated capability manifest of supported user options
     * (versions, schemas, descriptions, visibility). Mirrors {@link #SERVER_INFO}
     * in being open (no nonce, no signature). USER_OPTIONS_DESIGN.md D7.
     */
    public static final String USER_OPTIONS_MANIFEST = "useroptionsmanifest";

    /**
     * Write/update a single user option. Signed envelope + server-issued nonce.
     */
    public static final String SET_USER_OPTION = "setuseroption";

    /**
     * Bulk-reset all user options (bumps the per-user reset watermark). Signed
     * envelope + server-issued nonce.
     */
    public static final String RESET_USER_OPTIONS = "resetuseroptions";

    /**
     * Read this identity's own options. Signed, no nonce (idempotent self-read).
     */
    public static final String GET_USER_OPTIONS = "getuseroptions";

    /**
     * Read another identity's option projection (D10). Signed, no nonce,
     * rate-limited; subject to the option's visibility tier.
     */
    public static final String GET_USER_OPTION_PEER = "getuseroptionpeer";

    /**
     * Submit a read receipt (request-response, signed). Server verifies, stores
     * best-effort, and queues for the coalesced fan-out. READ_RECEIPT_DESIGN.md D10.
     */
    public static final String SUBMIT_READ_RECEIPT = "submitreadreceipt";

    /**
     * Subscribe to the dedicated read-receipt stream (request-stream, signed +
     * server-issued nonce). The nonce closes the F3 subscription-replay residual
     * (§8). Emits a catch-up snapshot then live coalesced batches.
     */
    public static final String RETRIEVE_READ_RECEIPTS = "retrievereadreceipts";

    /**
     * Open the transient typing stream (request-stream, signed once). The server
     * verifies the Ed25519 signature and binds the identity to the connection
     * (D3). TYPING_INDICATOR_DESIGN.md D2.
     */
    public static final String TYPING_SUBSCRIBE = "typingsubscribe";

    /**
     * Emit a plain fire-and-forget typing frame (carries only the conversation
     * hash). The sender is attributed from the connection-bound identity, never
     * the frame (D3).
     */
    public static final String TYPING_EMIT = "typingemit";

    // ===== User profile channel (USER_PROFILE_DESIGN.md §6.1, DR-032) =====
    // Six routes. The three writes carry a server-issued nonce and share the
    // `write-profile` rate bucket; the three reads are nonce-free (idempotent,
    // replay-harmless) and share `read-profile`.

    /**
     * Write the sealed profile card AND its grants in one signed request
     * (nonce, {@code write-profile}). Last-writer-wins on the nonce's ISSUE
     * TIME — never on a client clock (D5).
     */
    public static final String SET_USER_PROFILE = "setuserprofile";

    /**
     * Republish grants for an EXISTING epoch without rewriting the blob (nonce,
     * {@code write-profile}). The cheap half of grant maintenance: new
     * co-members and re-registered peers need a wrap, not ~93 KB of ciphertext
     * re-uploaded.
     */
    public static final String PUT_PROFILE_GRANTS = "putprofilegrants";

    /**
     * Tombstone the profile (nonce, {@code write-profile}). Blanks the blob and
     * drops the grants but KEEPS the row, so a straggler write with an older
     * nonce cannot resurrect what the user just removed (D6).
     */
    public static final String CLEAR_USER_PROFILE = "clearuserprofile";

    /**
     * Read your own profile back (signed, no nonce, {@code read-profile}).
     * Convergence for a second device: what was written, and the
     * {@code nonce_issue_time} a rewrite must beat.
     */
    public static final String GET_USER_PROFILE = "getuserprofile";

    /**
     * Read a peer's profile, returning the blob AND the caller's grant together
     * (signed, no nonce, {@code read-profile}). Gated on co-membership as
     * ANTI-ENUMERATION only — the security boundary is the grant (D9).
     */
    public static final String GET_USER_PROFILE_PEER = "getuserprofilepeer";

    /**
     * Batch {@code (key_epoch, blob_hash, updated_at)} for up to 50 identities
     * (signed, no nonce, {@code read-profile}). A client that renders a member
     * list without it is non-conformant, not merely slow: 200 members naively
     * fetched is ~18 MB per screen open (D11).
     */
    public static final String GET_PROFILE_DIGESTS = "getprofiledigests";

    /**
     * Storage quota, self-read (request-response, signed, nonce-free, rate-limited).
     * Returns {@code StorageQuotaStatusResponseBean} for the SIGNER only — a quota is readable by
     * its assignee and nobody else. Added in Messages 1.11.0 / rschat 0.9.1, alongside the QUOTA-1
     * fix that made the figures real.
     */
    public static final String GET_STORAGE_QUOTA = "getstoragequota";

    /**
     * Withdraw hosting of one or more of the SIGNER's own blobs to free quota (DR-037): request-response,
     * signed, nonce-free, idempotent, own rate bucket. A quota command, not a content command — the
     * message stays, no client is asked to delete anything, the owner may re-host the same ciphertext.
     * Messages 1.12.0 / rschat 0.9.1.
     */
    public static final String WITHDRAW_ATTACHMENT = "withdrawattachment";


    // ---- C182 E2EE calls (tkm-call/v1, DR-055): the three rschat routes of the protocol --------------------------
    // Payloads/answers are call objects and io.takamaka.messages.call.service.CallReplyBean as JSON TEXT, parsed with
    // the strict call parser (io.takamaka.messages.call.CallJson); refusals are typed spec §11 codes, never free text.
    // rschat stores nothing for any of them (no row, no log of the lookup; spec §7.1 N9, §8.3).

    /**
     * rschat's call nonce (request-response, no payload): the stateless §8.1 form bound to {@code aud = rschat:<net>},
     * held in memory for its 60 s window only — no {@code nonces} row. Answer: {@code CallReplyBean} {@code n}, {@code aud}.
     * Every {@code ring} and {@code lookup} carries one ({@code n}).
     */
    public static final String CALL_NONCE = "callnonce";

    /**
     * Ring (spec §7.1, request-response): a caller-signed {@code ring} object (signature context {@code tkm-call/v1/ring},
     * {@code aud = rschat:<net>}). rschat verifies the signature, the nonce, that the caller and every {@code to} are
     * registered, and 10 per minute / 100 per day per verified caller; then delivers {@code CALL_RING} live on each
     * callee's notification stream, or as an FCM push carrying {@code call_id}, {@code svc}, {@code f}, {@code mode}
     * only. No row. Answer: {@code CallReplyBean} ok, or a typed error.
     *
     * <p>[0.2] (C-16): the same route takes the ANSWERED NOTICE — a {@code ring} with {@code k = "answered"} signed by
     * the callee, {@code to = [f]} — checked like a ring and charged to the ring limits of {@code f}; rschat delivers
     * {@code CALL_ANSWERED} to {@code f}'s own devices (live, else a push of {@code call_id} only), never stored.
     *
     * <p>P2 (caller cancel, 2026-11-05): and the CALLER'S CANCEL — a {@code ring} with {@code k = "cancelled"} signed by
     * the caller with its ring's {@code call}, {@code svc}, {@code to}, {@code mode}. Signature, nonce, allow-list and
     * the caller's registration are checked; no ring budget is charged. rschat relays {@code CALL_CANCELLED} (live with
     * {@code signed_ring}, and a silent Android push with {@code data.ring}) only to the callees of a ring it admitted
     * with the same caller and call id in the last 90 s, at most once each; anything else is dropped silently. Answer:
     * ok (it never says what matched).
     */
    public static final String CALL_RING = "callring";
    /**
     * [0.4] tkm-call/v1 §7.11 (M9, 2026-11-03): the ad-hoc MEET NOTICE — a {@code meetnotice} object signed by the meet's
     * owner (or acting owner), checked like a ring (signature under the call context, rschat nonce, {@code svc} on the
     * allow-list, every {@code to} registered, {@code to} ≤ 100), charged as ring units, delivered as {@code CALL_MEET}
     * live or as a SILENT push, never rings and never occupies the callee's receive slots; no row stored.
     */
    public static final String CALL_MEETNOTICE = "callmeetnotice";

    /**
     * Registration lookup (spec §8.3, service → rschat, request-response): a {@code lookup} object signed by a call
     * service key on rschat's allow-list ({@code rschat.calls.services}), one identity per request. Answer:
     * {@code CallReplyBean} {@code reg} (the registration record verbatim) or {@code not_registered}. Not logged.
     */
    public static final String CALL_LOOKUP = "calllookup";

}
