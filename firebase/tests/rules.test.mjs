// Firestore rules (firestore.rules) against the local emulator: `npm test` in firebase/.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { deleteDoc, doc, getDoc, serverTimestamp, setDoc, updateDoc } from 'firebase/firestore';

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-rch',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
after(async () => { await env?.cleanup(); });
beforeEach(async () => { await env.clearFirestore(); });

const as = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();

/** What the app writes on the first sign-in (ProfileRepository.ensureExists). */
const newProfile = (extra = {}) => ({
  displayName: 'Ana Anić',
  privacyZoneM: 200,
  createdAt: serverTimestamp(),
  updatedAt: serverTimestamp(),
  ...extra,
});

async function seedAna() {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'users/ana'), {
      displayName: 'Ana Anić', privacyZoneM: 200, createdAt: new Date(0), updatedAt: new Date(0),
    });
  });
}

/** What the app writes for one change (ProfileRepository.update). */
const change = (fields) => ({ ...fields, updatedAt: serverTimestamp() });

describe('creating the profile', () => {
  test('a user creates their own profile', async () => {
    await assertSucceeds(setDoc(doc(as('ana'), 'users/ana'), newProfile()));
  });
  test('not someone else\'s', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/boris'), newProfile()));
  });
  test('not without signing in', async () => {
    await assertFails(setDoc(doc(anon(), 'users/ana'), newProfile()));
  });
  test('times come from the server', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana'), newProfile({ createdAt: new Date() })));
  });
  test('no extra fields', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana'), newProfile({ role: 'admin' })));
  });
  test('name up to 80 characters', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana'), newProfile({ displayName: 'x'.repeat(81) })));
  });
});

describe('reading', () => {
  test('a user reads their own profile', async () => {
    await seedAna();
    await assertSucceeds(getDoc(doc(as('ana'), 'users/ana')));
  });
  test('nobody else can', async () => {
    await seedAna();
    await assertFails(getDoc(doc(as('boris'), 'users/ana')));
    await assertFails(getDoc(doc(anon(), 'users/ana')));
  });
});

describe('changing settings', () => {
  test('weight between 20 and 300 kg, or none', async () => {
    await seedAna();
    const ref = doc(as('ana'), 'users/ana');
    await assertSucceeds(updateDoc(ref, change({ weightKg: 72.5 })));
    await assertSucceeds(updateDoc(ref, change({ weightKg: null })));
    await assertFails(updateDoc(ref, change({ weightKg: 5 })));
    await assertFails(updateDoc(ref, change({ weightKg: 300.5 })));
    await assertFails(updateDoc(ref, change({ weightKg: '72' })));
  });
  test('privacy zone is one of the offered values', async () => {
    await seedAna();
    const ref = doc(as('ana'), 'users/ana');
    await assertSucceeds(updateDoc(ref, change({ privacyZoneM: 500 })));
    await assertSucceeds(updateDoc(ref, change({ privacyZoneM: 0 })));
    await assertFails(updateDoc(ref, change({ privacyZoneM: 300 })));
  });
  test('every change stamps the server time', async () => {
    await seedAna();
    await assertFails(updateDoc(doc(as('ana'), 'users/ana'), { weightKg: 70 }));
  });
  test('the creation time never changes', async () => {
    await seedAna();
    await assertFails(updateDoc(doc(as('ana'), 'users/ana'), change({ createdAt: serverTimestamp() })));
  });
  test('nobody changes someone else\'s profile', async () => {
    await seedAna();
    await assertFails(updateDoc(doc(as('boris'), 'users/ana'), change({ weightKg: 99 })));
  });
});

describe('deleting', () => {
  test('a user deletes their own data', async () => {
    await seedAna();
    await assertSucceeds(deleteDoc(doc(as('ana'), 'users/ana')));
  });
  test('nobody else can', async () => {
    await seedAna();
    await assertFails(deleteDoc(doc(as('boris'), 'users/ana')));
  });
});

describe('everything else', () => {
  test('is closed until a later phase opens it', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana/activities/a1'), { distanceM: 5000 }));
    await assertFails(setDoc(doc(as('ana'), 'other/x'), { a: 1 }));
    await assertFails(getDoc(doc(as('ana'), 'other/x')));
  });
});
