// Tests for ../firestore.rules, run against the local Firestore emulator.
// The "demo-" project id means no real Firebase project can be reached.
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  collection, collectionGroup, deleteDoc, doc, getDoc, getDocs, setDoc, setLogLevel,
} from 'firebase/firestore';

let env;
let owner;
let stranger;
let anonymous;

before(async () => {
  setLogLevel('silent'); // every refused write would otherwise be logged
  env = await initializeTestEnvironment({
    projectId: 'demo-farol',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
  owner = env.authenticatedContext('alice').firestore();
  stranger = env.authenticatedContext('bob').firestore();
  anonymous = env.unauthenticatedContext().firestore();
});

beforeEach(() => env.clearFirestore());

after(() => env.cleanup());

const analysis = { target: 'example.com', type: 'DOMAIN', score: 70, date: 1700000000000, resultJson: '{}' };
const favorite = { target: 'example.com', addedAt: 1700000000000 };

const save = (db, path, data) => setDoc(doc(db, path), data);

/** Writes a document as an administrator would, without the rules. */
const seed = (path, data) => env.withSecurityRulesDisabled((ctx) => save(ctx.firestore(), path, data));

test('the owner can save, read and delete each kind of document', async () => {
  const documents = {
    'users/alice/analyses/1': analysis,
    'users/alice/favorites/example.com': favorite,
    'users/alice/settings/virustotal': { key: 'abc123' },
    'users/alice/settings/preferences': { theme: 'DARK', timeoutSeconds: 15 },
  };
  for (const [path, data] of Object.entries(documents)) {
    await assertSucceeds(save(owner, path, data));
    await assertSucceeds(getDoc(doc(owner, path)));
    await assertSucceeds(deleteDoc(doc(owner, path)));
  }
});

test('another user and a signed-out visitor cannot read, write or delete', async () => {
  const documents = {
    'users/alice/analyses/1': analysis,
    'users/alice/favorites/example.com': favorite,
    'users/alice/settings/virustotal': { key: 'abc123' },
    'users/alice/settings/preferences': { theme: 'DARK' },
  };
  for (const [path, data] of Object.entries(documents)) {
    await seed(path, data);
    for (const db of [stranger, anonymous]) {
      await assertFails(getDoc(doc(db, path)));
      await assertFails(save(db, path, data));
      await assertFails(deleteDoc(doc(db, path)));
    }
  }
});

test('an analysis without a score is accepted', async () => {
  await assertSucceeds(save(owner, 'users/alice/analyses/1', { ...analysis, score: null }));
});

test('an analysis with the wrong shape is refused', async () => {
  const { resultJson, ...withoutResult } = analysis;
  const wrong = [
    withoutResult,
    { ...analysis, extra: true },
    { ...analysis, target: '' },
    { ...analysis, target: 'a'.repeat(254) },
    { ...analysis, type: 'URL' },
    { ...analysis, score: -1 },
    { ...analysis, score: 101 },
    { ...analysis, score: 50.5 },
    { ...analysis, date: 0 },
    { ...analysis, date: 'today' },
    { ...analysis, resultJson: 'a'.repeat(100001) },
  ];
  for (const data of wrong) {
    await assertFails(save(owner, 'users/alice/analyses/1', data));
  }
  await assertFails(save(owner, 'users/alice/analyses/not-a-number', analysis));
});

test('a favourite must be named after its target and have no other fields', async () => {
  const path = 'users/alice/favorites/example.com';
  await assertFails(save(owner, path, { ...favorite, target: 'other.com' }));
  await assertFails(save(owner, path, { ...favorite, extra: true }));
  await assertFails(save(owner, path, { ...favorite, addedAt: 'today' }));
  await assertFails(save(owner, path, { target: 'example.com' }));
});

test('a VirusTotal key with the wrong shape is refused', async () => {
  const path = 'users/alice/settings/virustotal';
  await assertFails(save(owner, path, { key: '' }));
  await assertFails(save(owner, path, { key: 'with space' }));
  await assertFails(save(owner, path, { key: 'a'.repeat(129) }));
  await assertFails(save(owner, path, { key: 'abc123', extra: true }));
});

test('preferences can be saved one at a time, within their limits', async () => {
  const path = 'users/alice/settings/preferences';
  await assertSucceeds(setDoc(doc(owner, path), { theme: 'LIGHT' }, { merge: true }));
  await assertSucceeds(setDoc(doc(owner, path), { timeoutSeconds: 30 }, { merge: true }));
  await assertFails(save(owner, path, { theme: 'BLUE' }));
  await assertFails(save(owner, path, { timeoutSeconds: 0 }));
  await assertFails(save(owner, path, { timeoutSeconds: 121 }));
  await assertFails(save(owner, path, { extra: true }));
});

test('an old document with another shape can still be read and deleted', async () => {
  await seed('users/alice/analyses/old', { something: 'else' });
  await assertSucceeds(getDoc(doc(owner, 'users/alice/analyses/old')));
  await assertSucceeds(deleteDoc(doc(owner, 'users/alice/analyses/old')));
});

test('everything not listed in the rules is denied', async () => {
  await assertFails(save(owner, 'users/alice', { name: 'Alice' }));
  await assertFails(save(owner, 'users/alice/other/1', analysis));
  await assertFails(save(owner, 'users/alice/settings/other', { key: 'abc123' }));
  await assertFails(save(owner, 'public/1', analysis));
});

test('score settings are saved only in their encoded form', async () => {
  const db = env.authenticatedContext('alice').firestore();
  const ref = doc(db, 'users/alice/settings/preferences');
  await assertSucceeds(setDoc(ref, { score: '21.8,17.4,17.4,17.4,13.0,13.0,40,60,40,60' }, { merge: true }));
  await assertFails(setDoc(ref, { score: '21.75,17.4,17.4,17.4,13.0,13.0,40,60,40,60' }, { merge: true }));
  await assertFails(setDoc(ref, { score: '22,18,17' }, { merge: true }));
  // Weights that do not add up to 100.0, and a cap above 100.
  await assertFails(setDoc(ref, { score: '21.8,17.4,17.4,17.4,13.0,13.1,40,60,40,60' }, { merge: true }));
  await assertFails(setDoc(ref, { score: '21.8,17.4,17.4,17.4,13.0,13.0,101,60,40,60' }, { merge: true }));
  await assertFails(setDoc(ref, { score: 100 }, { merge: true }));
});

test('the rules of the calculation may follow the score settings', async () => {
  const path = 'users/alice/settings/preferences';
  const base = '21.8,17.4,17.4,17.4,13.0,13.0,40,60,40,60';
  const rules = '60,79,100,60,60,60,60,79,80,50,3,50,30,7,15,5,365,90,30,12,6,6,3,180,5,3,3,3,80,8,4,6,6,3,10,3,1,8,3,2';
  const ports = '22;80;443;8080;8443';
  const withRules = (limits, values, open) => save(owner, path, { score: `${base},${limits},${values},${open}` });
  await assertSucceeds(withRules(1, rules, ports));
  await assertSucceeds(withRules(0, rules, ''));
  await assertSucceeds(withRules(0, rules, Array(30).fill('65535').join(';')));
  await assertFails(withRules(2, rules, ports));
  await assertFails(withRules(1, `${rules},1`, ports));
  await assertFails(withRules(1, rules.replace('60,', ''), ports));
  await assertFails(withRules(1, rules, '22,80'));
  await assertFails(withRules(1, rules, Array(31).fill('80').join(';')));
  await assertFails(withRules(1, rules.replace('60,', '101,'), ports));
  // "Warning" above "Good".
  await assertFails(withRules(1, rules.replace('80,50,', '40,50,'), ports));
  await assertFails(save(owner, path, { score: `${base},1` }));
});

test('only the owner lists history, favorites and settings, and nobody across accounts', async () => {
  await seed('users/alice/analyses/1', analysis);
  for (const name of ['analyses', 'favorites', 'settings']) {
    const path = `users/alice/${name}`;
    await assertSucceeds(getDocs(collection(owner, path)));
    await assertFails(getDocs(collection(stranger, path)));
    await assertFails(getDocs(collection(anonymous, path)));
    await assertFails(getDocs(collectionGroup(owner, name)));
    await assertFails(getDocs(collectionGroup(stranger, name)));
  }
});

test('the largest values the app can write are accepted', async () => {
  // The app's ids have 16 digits (milliseconds times 1000); the rules allow up to 19.
  for (const id of ['1700000000000999', '9'.repeat(19)]) {
    await assertSucceeds(save(owner, `users/alice/analyses/${id}`, analysis));
  }
  await assertSucceeds(save(owner, 'users/alice/analyses/2', {
    ...analysis, target: 'a'.repeat(253), type: 'IP', score: 100, resultJson: 'a'.repeat(100000),
  }));
  await assertSucceeds(save(owner, 'users/alice/analyses/3', { ...analysis, score: 0 }));
  const name = 'a'.repeat(253);
  await assertSucceeds(save(owner, `users/alice/favorites/${name}`, { ...favorite, target: name }));
  await assertSucceeds(save(owner, 'users/alice/settings/virustotal', { key: 'a'.repeat(128) }));
});

test('the three preferences are saved together, at their limits', async () => {
  const path = 'users/alice/settings/preferences';
  const score = '100.0,0.0,0.0,0.0,0.0,0.0,100,100,100,100';
  await assertSucceeds(save(owner, path, { theme: 'SYSTEM', timeoutSeconds: 1, score }));
  await assertSucceeds(save(owner, path, { theme: 'DARK', timeoutSeconds: 120, score }));
  for (let cap = 6; cap < 10; cap += 1) {
    const parts = score.split(',');
    parts[cap] = '101';
    await assertFails(save(owner, path, { score: parts.join(',') }));
  }
});

test('the trusted sites are saved only in their encoded form, next to the other preferences', async () => {
  const path = 'users/alice/settings/preferences';
  const trust = (trusted) => setDoc(doc(owner, path), { trusted }, { merge: true });
  await assertSucceeds(save(owner, path, { theme: 'DARK', timeoutSeconds: 15 }));
  await assertSucceeds(trust('github.com subdomains critical,umaia.pt,xn--caf-dma.pt critical,8.8.8.8'));
  await assertSucceeds(trust('a'.repeat(10000)));
  await assertSucceeds(trust(''));
  await assertSucceeds(setDoc(doc(owner, path), { theme: 'LIGHT' }, { merge: true }));
  for (const wrong of ['GitHub.com', 'a.pt,', ',a.pt', 'a.pt b.pt', 'a.pt critical subdomains', 'https://a.pt', 'a'.repeat(10001), 5, ['a.pt']]) {
    await assertFails(trust(wrong));
  }
  await assertFails(setDoc(doc(stranger, path), { trusted: 'evil.example' }, { merge: true }));
});
