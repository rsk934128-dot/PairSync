const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_host_uid";
const BOB_UID = "bob_peer_uid";
const EVE_UID = "eve_attacker_uid";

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
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("pairing_sessions").get());
  await assertFails(unauthDb.collection("pairing_sessions").doc("789241").get());
  await assertFails(
    unauthDb.collection("pairing_sessions").doc("789241").set({
      syncCode: "789241",
      hostUid: ALICE_UID,
      hostDeviceId: "dev-alice-0001",
      hostDeviceName: "Pixel 9",
      memberUids: [ALICE_UID],
      status: "waiting",
      expiresAt: new Date(Date.now() + 600000),
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("PairingSession: host creates waiting session, peer pairs via short code, outsider denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  const past = new Date(Date.now() - 1000);
  const expires = new Date(Date.now() + 15 * 60 * 1000);

  // Mirror Kotlin create payload (no `id` field)
  await assertSucceeds(
    aliceDb.collection("pairing_sessions").doc("789241").set({
      syncCode: "789241",
      hostUid: ALICE_UID,
      hostDeviceId: "dev-alice-uuid-01",
      hostDeviceName: "Pixel Terminal",
      memberUids: [ALICE_UID],
      status: "waiting",
      expiresAt: expires,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Unfiltered list must fail; memberUids-filtered query succeeds
  await assertFails(aliceDb.collection("pairing_sessions").get());
  await assertSucceeds(
    aliceDb.collection("pairing_sessions").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Bob looks up waiting session by exact code and pairs
  await assertSucceeds(bobDb.collection("pairing_sessions").doc("789241").get());
  await assertSucceeds(
    bobDb.collection("pairing_sessions").doc("789241").update({
      peerDeviceId: "dev-bob-uuid-02",
      peerDeviceName: "Web Companion",
      memberUids: [ALICE_UID, BOB_UID],
      status: "paired",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Eve cannot read or hijack an already-paired session
  await assertFails(eveDb.collection("pairing_sessions").doc("789241").get());
  await assertFails(
    eveDb.collection("pairing_sessions").doc("789241").update({
      status: "closed",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Closing is terminal; subsequent updates fail
  await assertSucceeds(
    aliceDb.collection("pairing_sessions").doc("789241").update({
      status: "closed",
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    bobDb.collection("pairing_sessions").doc("789241").update({
      status: "paired",
      updatedAt: new Date(Date.now() - 50),
    })
  );
});

test("SyncRequest: members exchange and resolve requests with terminal state lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  const past = new Date(Date.now() - 2000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("pairing_sessions").doc("445566").set({
      syncCode: "445566",
      hostUid: ALICE_UID,
      hostDeviceId: "dev-alice-uuid-01",
      hostDeviceName: "Pixel Terminal",
      peerDeviceId: "dev-bob-uuid-02",
      peerDeviceName: "Desktop Browser",
      memberUids: [ALICE_UID, BOB_UID],
      status: "paired",
      expiresAt: new Date(Date.now() + 900000),
      createdAt: past,
      updatedAt: past,
    });
  });

  // Alice sends a permission request
  await assertSucceeds(
    aliceDb
      .collection("pairing_sessions")
      .doc("445566")
      .collection("sync_requests")
      .doc("req_001")
      .set({
        sessionId: "445566",
        senderUid: ALICE_UID,
        senderDeviceId: "dev-alice-uuid-01",
        senderDeviceName: "Pixel Terminal",
        memberUids: [ALICE_UID, BOB_UID],
        requestType: "PERMISSION",
        title: "Approve Session Access",
        payload: "Grant clipboard & command sync",
        status: "pending",
        createdAt: past,
        updatedAt: past,
      })
  );

  // Filtered list succeeds for Bob, unfiltered fails, Eve fails
  await assertSucceeds(
    bobDb
      .collection("pairing_sessions")
      .doc("445566")
      .collection("sync_requests")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    bobDb.collection("pairing_sessions").doc("445566").collection("sync_requests").get()
  );
  await assertFails(
    eveDb
      .collection("pairing_sessions")
      .doc("445566")
      .collection("sync_requests")
      .where("memberUids", "array-contains", EVE_UID)
      .get()
  );

  // Bob accepts the request
  await assertSucceeds(
    bobDb
      .collection("pairing_sessions")
      .doc("445566")
      .collection("sync_requests")
      .doc("req_001")
      .update({
        status: "accepted",
        respondedByDeviceId: "dev-bob-uuid-02",
        responseNote: "Approved instantaneously",
        updatedAt: new Date(Date.now() - 200),
      })
  );

  // Terminal state locking: cannot flip back to rejected
  await assertFails(
    aliceDb
      .collection("pairing_sessions")
      .doc("445566")
      .collection("sync_requests")
      .doc("req_001")
      .update({
        status: "rejected",
        respondedByDeviceId: "dev-alice-uuid-01",
        updatedAt: new Date(Date.now() - 100),
      })
  );
});

test("DeviceNode: strictly isolated to owner UID", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("device_nodes").doc("dev-alice-uuid-01").set({
      deviceId: "dev-alice-uuid-01",
      deviceName: "Pixel Terminal",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("device_nodes").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("device_nodes").get());
});
