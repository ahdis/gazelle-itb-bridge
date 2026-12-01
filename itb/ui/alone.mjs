// The walkthrough, part 3: a vendor runs one of the test cases that need nobody during the run. This script
// names the system under test in the test case's dialog, presses Submit, waits, and reads the simulator's report.
// Expected: SUCCESS, and the simulator's sequence PASSED in the report step.
//
//   ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaAsHcpBasicToken
//   ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaRsAcceptsValidTokens
//   ITB_VENDOR_PASSWORD=... OIDC_TEST_PASSWORD=... node itb/ui/alone.mjs oidcIdpCodeFlow
//
// The dialog gets the values of the test case's run script, from the same variables with the same defaults
// (run-iua-as.sh, run-iua-rs.sh, run-oidc-idp.sh), so it needs what that script needs. Another name: exit 2
// before a browser is opened.
//
//   OIDC_TEST_PASSWORD   oidcIdpCodeFlow only, required: the test user's password. It is typed into the dialog's
//                        secret field and goes nowhere else: not printed, not written to a file.
//   ITB_UI_PROGRESS=1    check the simulator's progress events live (capability progress-events): open "View log"
//                        once the session has started, leave it open, and fail unless entries of a simulator
//                        ("[<label>] ...") appear in it before the session ends. Needs the bridge as the adapter
//                        and a simulator whose sequence declares progress_url.
//
// Exit 0 only if the test case succeeded. In itb/out/ui/: <test case>-*.png and, with ITB_UI_PROGRESS=1,
// <test case>-progress-log.txt.
import { open, openTest, finished, stepReport, result, shot, fail, credentials, OUT, caption, reveal, reportDetails,
  openLog, logLines, progressEntries, closeLog, ended, fillDialog } from './lib.mjs';
import fs from 'node:fs';
import path from 'node:path';

const env = (name, fallback) => (process.env[name] || fallback).replace(/\/$/, '');
const REALM = env('OIDC_REALM_URL', 'http://127.0.0.1:8091/realms/ch-openid-connect');

// per test case: its name in ITB, the dialog's fields by a part of their label, the step whose report is the
// simulator's, and the transaction that must be PASSED in it
const TEST_CASES = {
  iuaAsHcpBasicToken: () => ({
    name: 'ch-iua Authorization Server: HCP Basic Token',
    intro: 'Part 3: the ch-iua client simulator (C) plays an Authorization Client and grades the vendor\'s Authorization Server.',
    fields: [
      { label: 'Metadata URL', value: env('IUA_AS_METADATA_URL', 'http://127.0.0.1:8101/.well-known/oauth-authorization-server') },
      { label: 'Resource the access token is requested for', value: env('IUA_AS_RESOURCE', 'http://127.0.0.1:8104/fhir') },
      { label: 'self-test', value: env('IUA_AS_SELF_TEST', 'true') }],
    report: "Wait for (C)'s grading report",
    transaction: 'ch-iua HCP Basic Token',
  }),
  iuaRsAcceptsValidTokens: () => ({
    name: 'ch-iua Resource Server: Accepts Valid Tokens',
    intro: 'Part 3: the ch-iua resource-server checker (D) sends genuine access tokens and grades the vendor\'s Resource Server.',
    fields: [
      { label: 'FHIR base URL', value: env('IUA_RS_BASE_URL', 'http://127.0.0.1:8105/fhir') },
      { label: 'Issuer name', value: env('IUA_RS_ISSUER_NAME', 'reference') },
      { label: 'reference fixture loaded', value: env('IUA_RS_FIXTURE_LOADED', 'true') }],
    report: "Wait for (D)'s grading report",
    transaction: 'ch-iua Accepts Valid Tokens',
  }),
  oidcIdpCodeFlow: () => ({
    name: 'ch-openid-connect identity provider: Authorization Code Flow',
    intro: 'Part 3: the ch-oidc RP simulator plays a relying party and grades the vendor\'s identity provider.',
    fields: [
      { label: 'Discovery URL', value: env('OIDC_IDP_DISCOVERY_URL', REALM + '/.well-known/openid-configuration') },
      { label: 'client_id under which', value: env('OIDC_IDP_CLIENT_ID', 'ch-oidc-test-client') },
      { label: 'registered redirect URI', value: env('OIDC_IDP_REDIRECT_URI', 'http://127.0.0.1:8092/callback') },
      { label: 'Test user the simulator logs in', value: env('OIDC_TEST_USER', 'test-hcp') },
      { label: 'Password of that test user', value: process.env.OIDC_TEST_PASSWORD, secret: true },
      { label: 'GLN of the test user', value: env('OIDC_TEST_GLN', '0200000000011') },
      { label: 'self-test', value: env('OIDC_IDP_SELF_TEST', 'true') }],
    report: "Wait for the simulator's grading report",
    transaction: 'ch-openid-connect Authorization Code Flow',
  }),
};

const id = process.argv[2];
if (!id || !TEST_CASES[id]) {
  console.error(`usage: node itb/ui/alone.mjs ${Object.keys(TEST_CASES).join(' | ')}\n`
    + (id ? `'${id}' is not a test case that runs alone. ` : '') + 'Nothing was opened or written.');
  process.exit(2);
}
if (id === 'oidcIdpCodeFlow' && !process.env.OIDC_TEST_PASSWORD) {
  console.error('OIDC_TEST_PASSWORD is not set: the password of the test user the simulator logs in. Give it in the '
    + 'environment of this command only; nothing was opened or written.');
  process.exit(2);
}
credentials();   // exit before anything else when there is no vendor password
const testCase = TEST_CASES[id]();
const PROGRESS = !!process.env.ITB_UI_PROGRESS;

/** With the log open: read the dialog every two seconds until the session has ended. */
async function watchTheLog(page, seconds) {
  await openLog(page);
  const samples = [];
  let entries = [];
  for (let i = 0; i < seconds / 2; i++) {
    await page.waitForTimeout(2000);
    const over = await ended(page);
    entries = progressEntries(await logLines(page));
    samples.push({ count: entries.length, over });
    if (samples.length === 1 || entries.length !== samples[samples.length - 2].count) {
      console.log(`  after ${2 * (i + 1)} s: ${entries.length} progress entries${over ? ' (the session has ended)' : ''}`);
    }
    if (over) break;
  }
  await shot(page, `${id}-progress-log`);
  fs.writeFileSync(path.join(OUT, `${id}-progress-log.txt`), entries.map(e => `[${e.label}] ${e.text}`).join('\n') + '\n');
  await closeLog(page);
  if (!samples.length || !samples[samples.length - 1].over) fail(`the test session has not ended after ${seconds} s`);
  const live = samples.filter(sample => !sample.over).map(sample => sample.count);
  const before = live.length ? Math.max(...live) : 0;
  console.log(`progress entries in the open log: ${entries.length} at the end, ${before} before the session ended `
    + `(itb/out/ui/${id}-progress-log.txt)`);
  if (before === 0) {
    fail('no progress entry appeared in the open session log before the session ended: does the simulator\'s sequence '
      + 'declare progress_url, and is the bridge the adapter?');
  }
}

const { browser, page } = await open();
try {
  await caption(page, testCase.intro, 5);
  await openTest(page, testCase.name);
  await shot(page, `${id}-0-before`);
  await caption(page, 'Nobody acts during this run. Press Start: the test case first asks for the system under test.', 4);
  await page.click('button:has-text("Start")');

  // the dialog: the system under test
  const secrets = await fillDialog(page, testCase.fields, { submit: false });
  for (const [label, type] of Object.entries(secrets)) console.log(`the field '${label}': ${type}`);
  await shot(page, `${id}-1-dialog`);
  await caption(page, 'The system under test: its address and what the simulator needs to know about it. Submit.', 5);
  await page.locator('.modal-content').last().locator('.modal-footer button:has-text("Submit")').click();
  await page.waitForTimeout(1500);

  if (PROGRESS) await watchTheLog(page, 180);
  else await finished(page, 180);
  await shot(page, `${id}-2-finished`);
  await caption(page, `Finished. Open the report of "${testCase.report}".`, 4);
  const { outcome, session } = await result(page);
  await reveal(page);
  const { text, dialog } = await stepReport(page, testCase.report);
  await shot(page, `${id}-3-report`);
  await caption(page, 'The simulator\'s verdict, with the checks it graded for this sequence.', 6);
  await reportDetails(page, dialog, 'The whole SimulationReport: every requirement the simulator graded, with its evidence.');
  const line = text.split('\n').find(l => l.includes(testCase.transaction + ' - ')) || '';
  const passed = text.includes(testCase.transaction + ' - PASSED');
  console.log(`${testCase.name}: ${outcome} (session ${session}); the report step: ${line.trim() || 'no line of the simulator'}`);
  if (outcome !== 'SUCCESS' || !passed) {
    console.log(text.slice(0, 2000));
    fail(`${testCase.name}: expected SUCCESS with the simulator's sequence PASSED`);
  }
  console.log(`ok  ${testCase.name}: SUCCESS, expected SUCCESS`);
} finally {
  await browser.close();
}
