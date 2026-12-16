// Firestore rules (firestore.rules) against the local emulator: `npm test` in firebase/.
import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  Bytes, collection, deleteDoc, doc, getDoc, getDocs, query, serverTimestamp, setDoc, updateDoc, where,
} from 'firebase/firestore';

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

/** What the app writes for a recorded run (ActivityDocs.kt). */
const activity = (extra = {}) => ({
  id: 'a1',
  sport: 'run',
  startTime: 1797448721965,
  zoneId: 'Europe/Belgrade',
  endTime: 1797450521965,
  elapsedMs: 1800000,
  activeMs: 1790000,
  movingMs: 1750000,
  distanceM: 5012.4,
  ascentM: 42.5,
  descentM: 40,
  minAltM: 80.2,
  maxAltM: 121,
  avgSpeed: 2.86,
  maxSpeed: 4.1,
  steps: 5210,
  avgCadence: 168.5,
  calories: null,
  title: 'Morning run',
  note: '',
  place: 'Beograd',
  source: 'recorded',
  sourceId: null,
  route: '_p~iF~ps|U_ulLnnqC_mqNvxq`@',
  splits: [{ index: 1, distanceM: 1000, movingMs: 350000, ascentM: 8 }],
  editedAt: 1797450600000,
  deletedAt: null,
  updatedAt: serverTimestamp(),
  ...extra,
});

const track = (extra = {}) => ({
  activityId: 'a1',
  part: 0,
  parts: 1,
  format: 1,
  data: Bytes.fromUint8Array(new Uint8Array(1000)),
  updatedAt: serverTimestamp(),
  ...extra,
});

async function seedRun() {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'users/ana/activities/a1'), activity({ updatedAt: new Date(0) }));
  });
}

describe('activities', () => {
  test('a user saves their own activity', async () => {
    await assertSucceeds(setDoc(doc(as('ana'), 'users/ana/activities/a1'), activity()));
  });
  test('not into someone else\'s account', async () => {
    await assertFails(setDoc(doc(as('boris'), 'users/ana/activities/a1'), activity()));
    await assertFails(setDoc(doc(anon(), 'users/ana/activities/a1'), activity()));
  });
  test('the id in the document is the document\'s id', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana/activities/a2'), activity()));
  });
  test('only the three sports and known sources', async () => {
    const ref = doc(as('ana'), 'users/ana/activities/a1');
    await assertFails(setDoc(ref, activity({ sport: 'swim' })));
    await assertFails(setDoc(ref, activity({ source: 'garmin' })));
    await assertSucceeds(setDoc(ref, activity({ sport: 'hike', source: 'strava', sourceId: '123' })));
  });
  test('numbers have the right type and range', async () => {
    const ref = doc(as('ana'), 'users/ana/activities/a1');
    await assertFails(setDoc(ref, activity({ distanceM: -1 })));
    await assertFails(setDoc(ref, activity({ distanceM: '5000' })));
    await assertFails(setDoc(ref, activity({ movingMs: 1.5 })));
    await assertFails(setDoc(ref, activity({ startTime: new Date() })));
    await assertFails(setDoc(ref, activity({ ascentM: 'a lot' })));
  });
  test('missing values may be null or left out', async () => {
    const { steps, avgCadence, minAltM, maxAltM, place, ...bare } = activity();
    await assertSucceeds(setDoc(doc(as('ana'), 'users/ana/activities/a1'), { ...bare, maxSpeed: null }));
  });
  test('text has limits', async () => {
    const ref = doc(as('ana'), 'users/ana/activities/a1');
    await assertFails(setDoc(ref, activity({ title: 'x'.repeat(81) })));
    await assertFails(setDoc(ref, activity({ note: 'x'.repeat(1001) })));
    await assertFails(setDoc(ref, activity({ place: 'x'.repeat(121) })));
  });
  test('no extra fields, and the required ones are there', async () => {
    const ref = doc(as('ana'), 'users/ana/activities/a1');
    await assertFails(setDoc(ref, activity({ heartRate: 150 })));
    const { title, ...untitled } = activity();
    await assertFails(setDoc(ref, untitled));
  });
  test('every write stamps the server time', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana/activities/a1'), activity({ updatedAt: new Date() })));
  });
  test('deleting is marking it deleted', async () => {
    await seedRun();
    const ref = doc(as('ana'), 'users/ana/activities/a1');
    await assertSucceeds(setDoc(ref, activity({ deletedAt: 1797450700000, editedAt: 1797450700000 })));
    await assertFails(setDoc(ref, activity({ deletedAt: 'yes' })));
  });
  test('a user reads and lists their own activities, changed since a time', async () => {
    await seedRun();
    await assertSucceeds(getDoc(doc(as('ana'), 'users/ana/activities/a1')));
    await assertSucceeds(getDocs(query(collection(as('ana'), 'users/ana/activities'), where('updatedAt', '>', new Date(0)))));
  });
  test('nobody else reads or deletes them', async () => {
    await seedRun();
    await assertFails(getDoc(doc(as('boris'), 'users/ana/activities/a1')));
    await assertFails(getDocs(collection(as('boris'), 'users/ana/activities')));
    await assertFails(deleteDoc(doc(as('boris'), 'users/ana/activities/a1')));
    await assertSucceeds(deleteDoc(doc(as('ana'), 'users/ana/activities/a1')));
  });
});

describe('tracks', () => {
  test('a user saves the parts of their track', async () => {
    await assertSucceeds(setDoc(doc(as('ana'), 'users/ana/tracks/a1_0'), track({ parts: 2 })));
    await assertSucceeds(setDoc(doc(as('ana'), 'users/ana/tracks/a1_1'), track({ part: 1, parts: 2 })));
  });
  test('the id is the activity and the part', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana/tracks/a1'), track()));
    await assertFails(setDoc(doc(as('ana'), 'users/ana/tracks/a1_1'), track()));
    await assertFails(setDoc(doc(as('ana'), 'users/ana/tracks/a1_0'), track({ part: 1, parts: 1 })));
  });
  test('a part holds at most 900 KB of bytes', async () => {
    const ref = doc(as('ana'), 'users/ana/tracks/a1_0');
    await assertSucceeds(setDoc(ref, track({ data: Bytes.fromUint8Array(new Uint8Array(900000)) })));
    await assertFails(setDoc(ref, track({ data: Bytes.fromUint8Array(new Uint8Array(900001)) })));
    await assertFails(setDoc(ref, track({ data: 'not bytes' })));
  });
  test('only the known format, with the server time', async () => {
    const ref = doc(as('ana'), 'users/ana/tracks/a1_0');
    await assertFails(setDoc(ref, track({ format: 2 })));
    await assertFails(setDoc(ref, track({ updatedAt: new Date() })));
  });
  test('nobody else reads or writes them', async () => {
    await assertFails(setDoc(doc(as('boris'), 'users/ana/tracks/a1_0'), track()));
    await env.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), 'users/ana/tracks/a1_0'), track({ updatedAt: new Date(0) }));
    });
    await assertFails(getDoc(doc(as('boris'), 'users/ana/tracks/a1_0')));
    await assertSucceeds(getDoc(doc(as('ana'), 'users/ana/tracks/a1_0')));
    await assertSucceeds(deleteDoc(doc(as('ana'), 'users/ana/tracks/a1_0')));
  });
});

describe('everything else', () => {
  test('is closed', async () => {
    await assertFails(setDoc(doc(as('ana'), 'users/ana/medals/m1'), { a: 1 }));
    await assertFails(setDoc(doc(as('ana'), 'other/x'), { a: 1 }));
    await assertFails(getDoc(doc(as('ana'), 'other/x')));
  });
});
