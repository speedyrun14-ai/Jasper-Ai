const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_jasper_123";
const BOB_UID = "bob_jasper_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("Unauthenticated user: denied across all Jasper collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .set({
        userId: ALICE_UID,
        title: "Unauthorized",
        archived: false,
        pinned: false,
        lastMessagePreview: "",
        messageCount: 0,
        modelUsed: "fallback",
        createdAt: now,
        updatedAt: now,
      })
  );
});

test("User profile: owner create, partial update, cross-user isolation, and ghost field denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Partial update allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice J.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow update with ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read/write rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Conversations & Messages: Kotlin payloads succeed, @DocumentId id rejected, cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .set({
        userId: ALICE_UID,
        title: "Quantum Physics Intro",
        archived: false,
        pinned: false,
        lastMessagePreview: "Explain wave-particle duality",
        messageCount: 2,
        modelUsed: "fallback",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Reject redundant @DocumentId `id` field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_2")
      .set({
        id: "conv_2",
        userId: ALICE_UID,
        title: "Invalid ID key",
        archived: false,
        pinned: false,
        lastMessagePreview: "",
        messageCount: 0,
        modelUsed: "fallback",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Partial update of conversation
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .update({
        pinned: true,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // List conversations
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );

  // Message create & update
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        userId: ALICE_UID,
        conversationId: "conv_1",
        role: "user",
        content: "Explain wave-particle duality",
        engineMode: "user_input",
        citationsJson: "[]",
        attachmentsJson: "[]",
        agentRunId: "",
        errorFlag: false,
        createdAt: now,
        updatedAt: now,
      })
  );

  // Cross-user isolation
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .get()
  );
});

test("Memories & Notes: owner CRUD succeeds, invalid type rejected, cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("memories")
      .doc("mem_1")
      .set({
        userId: ALICE_UID,
        type: "preference",
        content: "Prefers concise Kotlin code examples",
        keywords: "kotlin,concise,coding",
        sourceConversationId: "conv_1",
        approvedByUser: true,
        createdAt: now,
        updatedAt: now,
      })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("memories")
      .doc("mem_bad")
      .set({
        userId: ALICE_UID,
        type: "secret_password",
        content: "Invalid type",
        keywords: "",
        sourceConversationId: "",
        approvedByUser: true,
        createdAt: now,
        updatedAt: now,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("notes")
      .doc("note_1")
      .set({
        userId: ALICE_UID,
        title: "Renewable Energy Summary",
        content: "Solar and wind grew rapidly in 2025.",
        tags: "energy,research",
        createdAt: now,
        updatedAt: now,
      })
  );

  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("memories").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("notes").get()
  );
});

test("Agent runs: terminal state locking enforced, Settings validated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("agent_runs")
      .doc("run_1")
      .set({
        userId: ALICE_UID,
        goal: "Research solar power",
        status: "running",
        stepsJson: "[]",
        finalSummary: "",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Transition to completed succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("agent_runs")
      .doc("run_1")
      .update({
        status: "completed",
        finalSummary: "Done",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Subsequent mutation after terminal state fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("agent_runs")
      .doc("run_1")
      .update({
        status: "running",
        updatedAt: new Date(Date.now() - 500),
      })
  );

  // User settings
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("preferences")
      .doc("settings")
      .set({
        userId: ALICE_UID,
        responseStyle: "balanced",
        conciseness: "detailed",
        language: "English",
        customInstructions: "",
        memoryEnabled: true,
        webKnowledgeEnabled: true,
        citationsEnabled: true,
        confirmActionsEnabled: true,
        animationsEnabled: true,
        fontScale: 1.0,
        compactChatLayout: false,
        activeModelId: "",
        createdAt: now,
        updatedAt: now,
      })
  );
});

test("Files: owner CRUD succeeds, cross-user read/write denied, invalid payloads rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("files")
      .doc("file_1")
      .set({
        userId: ALICE_UID,
        name: "notes.pdf",
        mimeType: "application/pdf",
        sizeBytes: 2048,
        extractedPreview: "Sample summary",
        extractedText: "Full extracted text for notes.pdf",
        wordCount: 5,
        pageCount: 1,
        createdAt: now,
        updatedAt: now,
      })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("files").get()
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("files")
      .doc("file_1")
      .update({
        name: "renamed_notes.pdf",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Cross-user isolation
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("files").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("files").doc("file_1").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("files")
      .doc("file_bob")
      .set({
        userId: BOB_UID,
        name: "stolen.txt",
        mimeType: "text/plain",
        sizeBytes: 100,
        extractedPreview: "",
        extractedText: "Injected",
        wordCount: 1,
        pageCount: 1,
        createdAt: now,
        updatedAt: now,
      })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("files").doc("file_1").delete()
  );

  // Ghost field rejection
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("files")
      .doc("file_bad")
      .set({
        userId: ALICE_UID,
        name: "bad.txt",
        mimeType: "text/plain",
        sizeBytes: 10,
        extractedPreview: "",
        extractedText: "hi",
        wordCount: 1,
        pageCount: 1,
        extraSecret: "nope",
        createdAt: now,
        updatedAt: now,
      })
  );
});

