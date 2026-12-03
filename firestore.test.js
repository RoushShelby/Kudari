const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_driver_123";
const BOB_UID = "bob_driver_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTripPayload(userId, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId,
    title: "Coastal Highway Run",
    destinationLabel: "Santa Monica Pier",
    distanceMeters: 14520.5,
    durationSeconds: 1120,
    maxSpeedMph: 68.4,
    avgSpeedMph: 42.1,
    avgAccelerationMs2: 1.45,
    maxAccelerationMs2: 3.8,
    speedLimitViolations: 2,
    maxExcessSpeedMph: 8.4,
    speedingDurationSeconds: 45,
    mapStyle: "MIDNIGHT",
    lineStyle: "SPEED_HEATMAP",
    lineColorKey: "CYAN",
    trafficSummary: "Moderate flow • 3 min delay",
    speedSamples: [
      { t: 0, speed: 0.0, limit: 35.0, accel: 0.2 },
      { t: 60, speed: 44.5, limit: 40.0, accel: 1.6 },
    ],
    routePoints: [
      { lat: 34.0195, lng: -118.4912, speed: 0.0 },
      { lat: 34.0251, lng: -118.4810, speed: 44.5 },
    ],
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

function validPrefsPayload(userId, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId,
    mapStyle: "MIDNIGHT",
    lineStyle: "NEON_SOLID",
    lineColorKey: "CYAN",
    lineWidthDp: 5.0,
    useMetricUnits: false,
    defaultSpeedLimitMph: 45,
    vibrationAlertEnabled: true,
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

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

test("Unauthenticated user cannot read or write trips or preferences", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("trips").get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("trips")
      .doc("trip_1")
      .set(validTripPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("preferences")
      .doc("settings")
      .set(validPrefsPayload(ALICE_UID))
  );
});

test("Authenticated owner can create, list, rename, and delete own trips", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tripsCol = aliceDb.collection("users").doc(ALICE_UID).collection("trips");

  await assertSucceeds(tripsCol.doc("trip_001").set(validTripPayload(ALICE_UID)));
  await assertSucceeds(tripsCol.orderBy("createdAt", "desc").get());
  await assertSucceeds(tripsCol.doc("trip_001").get());

  // Partial update: only title and updatedAt allowed
  await assertSucceeds(
    tripsCol.doc("trip_001").update({
      title: "Evening Commute Renamed",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject modifying immutable or telemetry fields on update
  await assertFails(
    tripsCol.doc("trip_001").update({
      maxSpeedMph: 10.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    tripsCol.doc("trip_001").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(tripsCol.doc("trip_001").delete());
});

test("Owner cannot inject ghost fields, @DocumentId id key, future timestamps, or invalid enums", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tripsCol = aliceDb.collection("users").doc(ALICE_UID).collection("trips");

  await assertFails(
    tripsCol.doc("trip_ghost").set(validTripPayload(ALICE_UID, { isVerified: true }))
  );
  await assertFails(
    tripsCol.doc("trip_with_id").set(validTripPayload(ALICE_UID, { id: "trip_with_id" }))
  );
  await assertFails(
    tripsCol
      .doc("trip_future")
      .set(validTripPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );
  await assertFails(
    tripsCol.doc("trip_bad_enum").set(validTripPayload(ALICE_UID, { lineStyle: "INVALID_LINE" }))
  );
  await assertFails(
    tripsCol.doc("trip_bad_uid").set(validTripPayload(BOB_UID))
  );
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's trips and preferences", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("trips")
      .doc("alice_trip")
      .set(validTripPayload(ALICE_UID));
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("preferences")
      .doc("settings")
      .set(validPrefsPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("trips").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("trips").doc("alice_trip").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("trips")
      .doc("alice_trip")
      .update({ title: "Hijacked", updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").get()
  );
});

test("Authenticated owner can create and update preferences with valid bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const prefDoc = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences")
    .doc("settings");

  await assertSucceeds(prefDoc.set(validPrefsPayload(ALICE_UID)));
  await assertSucceeds(
    prefDoc.update({
      mapStyle: "SATELLITE",
      lineStyle: "DASHED_TACTICAL",
      lineColorKey: "AMBER",
      lineWidthDp: 7.0,
      useMetricUnits: true,
      defaultSpeedLimitMph: 55,
      vibrationAlertEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    prefDoc.update({
      lineWidthDp: 40.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Community road_reports: active query, driver confirmation, owner resolve, and spoofing guards", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  const validReport = {
    reporterId: ALICE_UID,
    reportType: "POLICE",
    lat: 37.7749,
    lng: -122.4194,
    note: "Speed trap near exit 12",
    confirmations: 1,
    active: true,
    createdAt: past,
    updatedAt: past,
  };

  // Unauthenticated blocked
  await assertFails(unauthDb.collection("road_reports").where("active", "==", true).get());
  await assertFails(unauthDb.collection("road_reports").doc("rep_1").set(validReport));

  // Alice creates valid report
  await assertSucceeds(aliceDb.collection("road_reports").doc("rep_1").set(validReport));

  // Filtered active query succeeds; unfiltered query rejected
  await assertSucceeds(bobDb.collection("road_reports").where("active", "==", true).get());
  await assertFails(bobDb.collection("road_reports").get());

  // Bob confirms (+1) succeeds, but inflating +10 or resolving Alice's report fails
  await assertSucceeds(
    bobDb.collection("road_reports").doc("rep_1").update({
      confirmations: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("road_reports").doc("rep_1").update({
      confirmations: 12,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("road_reports").doc("rep_1").update({
      active: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection("road_reports").doc("rep_1").delete());

  // Alice resolves her own report (terminal state locks further updates)
  await assertSucceeds(
    aliceDb.collection("road_reports").doc("rep_1").update({
      active: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("road_reports").doc("rep_1").update({
      confirmations: 3,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertSucceeds(aliceDb.collection("road_reports").doc("rep_1").delete());
});

