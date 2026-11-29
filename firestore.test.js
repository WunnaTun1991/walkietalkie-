const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_1";
const BOB_UID = "bob_uid_2";
const CHARLIE_UID = "charlie_uid_3";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("directory").doc(ALICE_UID).get());
  await assertFails(unauth.collection("channels").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(unauth.collection("voice_packets").where("memberUids", "array-contains", ALICE_UID).get());
});

test("UserAccount PII is owner-only and validates presence, pttMode, and gain bounds", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Ko Aung",
      phoneNumber: "+959123456789",
      bio: "Yangon Base",
      presenceStatus: "online",
      pttMode: "hold",
      playbackAuto: true,
      playbackGain: 1.5,
      recordingAuto: true,
      recordingGain: 1.2,
      noiseReduction: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read or modify Alice's private UserAccount (phoneNumber PII isolated)
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(bob.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" }));

  // Alice can switch presenceStatus to solo/busy/offline and pttMode to tap
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      presenceStatus: "solo",
      pttMode: "tap",
      playbackAuto: false,
      playbackGain: 3.0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid presenceStatus or out-of-range gain or immutable createdAt change
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      presenceStatus: "invisible",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      playbackGain: 10.0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Phone lookup allows exact get only and blocks list scraping", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const hash = "abc123def456";

  await assertSucceeds(
    alice.collection("phone_lookup").doc(hash).set({
      userId: ALICE_UID,
      displayName: "Ko Aung",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(bob.collection("phone_lookup").doc(hash).get());
  await assertFails(bob.collection("phone_lookup").get());
  await assertFails(bob.collection("phone_lookup").doc(hash).update({ displayName: "Hijacked", updatedAt: new Date(Date.now() - 500) }));
});

test("Directory enforces friendUids list scoping and owner-only writes", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlie = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await assertSucceeds(
    alice.collection("directory").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Ko Aung",
      bio: "Online now",
      presenceStatus: "online",
      speakingActive: false,
      speakingChannelId: "",
      friendUids: [ALICE_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob can query directory with array-contains BOB_UID
  await assertSucceeds(bob.collection("directory").where("friendUids", "array-contains", BOB_UID).get());
  // Unfiltered list fails
  await assertFails(charlie.collection("directory").get());
  // Charlie cannot edit Alice's directory
  await assertFails(charlie.collection("directory").doc(ALICE_UID).update({ presenceStatus: "offline", updatedAt: new Date(Date.now() - 500) }));
});

test("Friendships support request, accept, reject, and voice mute toggle", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlie = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const fid = `${ALICE_UID}_${BOB_UID}`;
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("friendships").doc(fid).set({
      memberUids: [ALICE_UID, BOB_UID],
      requesterId: ALICE_UID,
      recipientId: BOB_UID,
      status: "pending",
      mutedUids: [],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice cannot self-accept her own outgoing request
  await assertFails(
    alice.collection("friendships").doc(fid).update({
      status: "accepted",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob accepts
  await assertSucceeds(
    bob.collection("friendships").doc(fid).update({
      status: "accepted",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice mutes Bob's voice
  await assertSucceeds(
    alice.collection("friendships").doc(fid).update({
      mutedUids: [BOB_UID],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Charlie cannot read or modify Alice-Bob friendship
  await assertFails(charlie.collection("friendships").doc(fid).get());
  await assertFails(charlie.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get());
});

test("Channels enforce creator approval, join requests, messages, and live voice packets", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlie = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const chId = "ch_shwedagon_1";
  const now = new Date(Date.now() - 3000);

  await assertSucceeds(
    alice.collection("channels").doc(chId).set({
      name: "Yangon Ops",
      description: "Main team",
      channelCode: "YGN101",
      ownerId: ALICE_UID,
      ownerName: "Ko Aung",
      requireApproval: true,
      memberUids: [ALICE_UID],
      mutedMemberUids: [],
      activeSpeakerId: "",
      activeSpeakerName: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot force-join a requireApproval == true channel directly
  await assertFails(
    bob.collection("channels").doc(chId).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob submits a join request
  await assertSucceeds(
    bob.collection("channels").doc(chId).collection("join_requests").doc(BOB_UID).set({
      channelId: chId,
      channelOwnerId: ALICE_UID,
      requesterId: BOB_UID,
      requesterName: "Mg Bob",
      status: "pending",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice (creator) approves Bob's join request and adds Bob to channel members
  await assertSucceeds(
    alice.collection("channels").doc(chId).collection("join_requests").doc(BOB_UID).update({
      status: "approved",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    alice.collection("channels").doc(chId).update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob (now a member) can update PTT speaking indicator & send photo/text messages & voice packets
  await assertSucceeds(
    bob.collection("channels").doc(chId).update({
      activeSpeakerId: BOB_UID,
      activeSpeakerName: "Mg Bob",
      speakingStartedAt: new Date(Date.now() - 900),
      updatedAt: new Date(Date.now() - 900),
    })
  );
  await assertSucceeds(
    bob.collection("channels").doc(chId).collection("messages").doc("msg_1").set({
      channelId: chId,
      senderId: BOB_UID,
      senderName: "Mg Bob",
      type: "text",
      text: "Mingalaba!",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: new Date(Date.now() - 800),
    })
  );
  await assertSucceeds(
    bob.collection("voice_packets").doc("pkt_1").set({
      channelId: chId,
      channelName: "Yangon Ops",
      senderId: BOB_UID,
      senderName: "Mg Bob",
      sequence: 0,
      audioBase64: "AAAA",
      finalPacket: true,
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: new Date(Date.now() - 700),
    })
  );

  // Charlie (non-member) cannot read Bob/Alice messages, run unfiltered queries, or query for Alice's membership
  await assertFails(charlie.collection("channels").doc(chId).collection("messages").doc("msg_1").get());
  await assertFails(charlie.collection("channels").doc(chId).collection("messages").get());
  await assertFails(charlie.collection("channels").doc(chId).collection("messages").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(charlie.collection("channels").get());
  await assertFails(charlie.collection("voice_packets").where("memberUids", "array-contains", BOB_UID).get());
});
