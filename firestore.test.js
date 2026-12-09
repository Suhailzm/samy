const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_samy_123";
const BOB_UID = "bob_samy_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

const pastDate = (offsetMs = 5000) => new Date(Date.now() - offsetMs);
const futureDate = () => new Date(Date.now() + 60000);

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const userRef = unauthDb.collection("users").doc(ALICE_UID);

  await assertFails(userRef.get());
  await assertFails(userRef.collection("projects").get());
  await assertFails(userRef.collection("shoots").get());
  await assertFails(userRef.collection("payments").get());
  await assertFails(userRef.collection("settings").get());
});

test("Owner can CRUD Projects, Shoots, Payments, and Privacy Lock settings", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = aliceDb.collection("users").doc(ALICE_UID);
  const created = pastDate(10000);
  const updated = pastDate(1000);

  // Profile
  await assertSucceeds(
    userRef.set({
      userId: ALICE_UID,
      displayName: "Samy Studio",
      email: "samy@example.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Project create (without workType) & transition through all workflow steps with separate timestamps
  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").set({
      userId: ALICE_UID,
      client: "Rahul Sharma",
      projectName: "Cinematic Film",
      quantity: 1,
      amount: 1500,
      editDate: "2026-11-18",
      editedDate: "",
      editedAt: "",
      sentToClientAt: "",
      changesRequestedAt: "",
      changesDoneAt: "",
      closedAt: "",
      driveNumber: "Drive 04",
      notes: "Warm color tone",
      status: "EDITING_CHAL_RAHI_HAI",
      history: [{ timestamp: "18 Nov 2026, 10:00 AM", action: "Project banaya gaya", note: "" }],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").update({
      status: "EDITED",
      editedDate: "2026-11-18",
      editedAt: "2026-11-18T14:30",
      history: [
        { timestamp: "18 Nov 2026, 10:00 AM", action: "Project banaya gaya", note: "" },
        { timestamp: "18 Nov 2026, 02:30 PM", action: "Edited", note: "Editing complete", eventAt: "2026-11-18T14:30", fromStage: "EDITING_CHAL_RAHI_HAI", toStage: "EDITED" },
      ],
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").update({
      status: "CLIENT_KO_BHEJA",
      sentToClientAt: "2026-11-18T18:15",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").update({
      status: "CLIENT_NE_CHANGES_DIYE",
      changesRequestedAt: "2026-11-19T09:45",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").update({
      status: "CHANGES_HO_GAYE",
      changesDoneAt: "2026-11-19T12:20",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").update({
      status: "PROJECT_CLOSE",
      closedAt: "2026-11-19T13:50",
      updatedAt: updated,
    })
  );

  // Undo back to CHANGES_HO_GAYE preserving all historical timestamps
  await assertSucceeds(
    userRef.collection("projects").doc("proj_1").update({
      status: "CHANGES_HO_GAYE",
      updatedAt: updated,
    })
  );

  // Shoot create & update
  await assertSucceeds(
    userRef.collection("shoots").doc("shoot_1").set({
      userId: ALICE_UID,
      client: "Rahul Sharma",
      functionName: "Sangeet Night",
      shootDate: "2026-11-22",
      amount: 18000,
      duration: "FULL_DAY",
      style: "CANDID_TRAD",
      venue: "Royal Lawn",
      notes: "2 cameras",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Payment create with separate EDITING & SHOOT categories
  await assertSucceeds(
    userRef.collection("payments").doc("pay_1").set({
      userId: ALICE_UID,
      amount: 10000,
      date: "2026-11-19",
      note: "Editing UPI Advance",
      category: "EDITING",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    userRef.collection("payments").doc("pay_2").set({
      userId: ALICE_UID,
      amount: 5000,
      date: "2026-11-20",
      note: "Shoot Advance",
      category: "SHOOT",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Lock settings create & update
  await assertSucceeds(
    userRef.collection("settings").doc("privacy_lock").set({
      userId: ALICE_UID,
      pinHash: "03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4",
      biometricEnabled: true,
      autoLockSeconds: 60,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner list queries
  await assertSucceeds(userRef.collection("projects").get());
  await assertSucceeds(userRef.collection("shoots").get());
  await assertSucceeds(userRef.collection("payments").get());
  await assertSucceeds(userRef.collection("settings").get());
});

test("Cross-user isolation and strict validation bounds are enforced", async () => {
  const ts = pastDate(10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE_UID).collection("projects").doc("p1").set({
      userId: ALICE_UID,
      client: "Private Client",
      projectName: "Wedding Full",
      workType: "Traditional",
      quantity: 1,
      amount: 20000,
      editDate: "2026-11-19",
      status: "EDITING_CHAL_RAHI_HAI",
      history: [],
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Cross-user denied
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("p1").get());

  // Invalid bounds denied for owner
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = aliceDb.collection("users").doc(ALICE_UID);

  // Negative/zero payment rejected
  await assertFails(
    userRef.collection("payments").doc("pay_bad").set({
      userId: ALICE_UID,
      amount: 0,
      date: "2026-11-19",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Invalid status rejected
  await assertFails(
    userRef.collection("projects").doc("proj_bad").set({
      userId: ALICE_UID,
      client: "Test",
      projectName: "Test",
      workType: "Edit",
      quantity: 1,
      amount: 1000,
      editDate: "2026-11-19",
      status: "UNKNOWN_STATUS",
      history: [],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Ghost field & future timestamp rejected
  await assertFails(
    userRef.collection("shoots").doc("shoot_bad").set({
      id: "shoot_bad",
      userId: ALICE_UID,
      client: "Test",
      functionName: "Haldi",
      shootDate: "2026-11-19",
      amount: 5000,
      duration: "HALF_DAY",
      style: "CANDID",
      createdAt: futureDate(),
      updatedAt: futureDate(),
    })
  );
});
