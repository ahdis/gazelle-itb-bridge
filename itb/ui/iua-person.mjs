// The walkthrough, part 2: a vendor runs "ch-iua HCP Token Request, run by a person" in ITB's user interface.
// This script is the person: it fills the onboarding dialog with the ch-iua reference client, opens (B)'s
// instructions with the view button, reads the session's issuer from them, closes both dialogs, runs
// ch-iua-simulator's iua-client.py against that issuer while (B) waits, and reads (B)'s grading report.
// Expected: SUCCESS, and (B)'s sequence PASSED in the report step.
//
//   ITB_VENDOR_PASSWORD=... node itb/ui/iua-person.mjs
//
//   CH_IUA_SIMULATOR   a checkout of ch-iua-simulator (private), for iua-client.py; by default the directory
//                      ch-iua-simulator next to this repository
//   IUA_AS_SIM_WORK    (B)'s work directory, default /tmp/ch-iua-as-sim, where (B) keeps its copy of the
//                      reference client; read at run time, nothing of it is copied
//
//   ITB_UI_PROGRESS=1  check (B)'s progress events live (capability progress-events): open "View log" before the
//                      client runs, leave it open, and fail unless entries of a simulator ("[<label>] ...")
//                      appear in it while the client runs and before the session ends. Needs the bridge as the
//                      adapter and a (B) that declares progress_url; the Python reference adapter forwards none.
//   ITB_UI_PROGRESS_STEPS   with it: (B)'s step names in the order of the client's steps, comma separated; the
//                      first entry of each must come in that order. Unset, the order is not checked.
//
// Needs what run-iua-person.sh needs. In the user interface the acknowledgement is ITB's own dialog, so the
// adapter sees the messaging steps only. Exit 0 only if the test case succeeded.
// In itb/out/ui/: iua-*.png, iua-instruction.txt, iua-client.log (the client's log may hold tokens of the
// test session; the directory is not tracked).
import { open, openTest, finished, stepReport, result, shot, fail, credentials, OUT, caption, reveal, reportDetails, terminal,
  openLog, logLines, progressEntries, closeLog, ended, liveTerminal, VIDEO, fillDialog } from './lib.mjs';
import { spawn, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const NAME = 'ch-iua HCP Token Request, run by a person';
const CLIENT = 'ch-iua-reference-client';
const here = path.dirname(fileURLToPath(import.meta.url));
const IUA = process.env.CH_IUA_SIMULATOR || path.resolve(here, '..', '..', '..', 'ch-iua-simulator');
const WORK = process.env.IUA_AS_SIM_WORK || '/tmp/ch-iua-as-sim';
const PROGRESS = !!process.env.ITB_UI_PROGRESS;
const PROGRESS_STEPS = (process.env.ITB_UI_PROGRESS_STEPS || '').split(',').map(step => step.trim()).filter(Boolean);

/**
 * Run the client without blocking the page, so that the open log can be read while it runs. onLine gets each line
 * of its output as it comes. pause (seconds, video mode only): the client waits that long before each HTTP request,
 * so that a viewer can follow it; the client itself is not changed (a wrapper delays urllib's opener). JWK Set
 * requests are not delayed: the client's own check of the last token must come before (B) ends, 2 s after it.
 */
function runClient(args, { onLine = null, pause = 0 } = {}) {
  return new Promise(resolve => {
    const wrapper = 'import runpy, sys, time, urllib.request\n'
      + `pause = ${Number(pause) || 0}\n`
      + 'open_ = urllib.request.OpenerDirector.open\n'
      + 'def slow(self, req, *a, **k):\n    url = getattr(req, "full_url", str(req))\n    if not url.rstrip("/").endswith("/jwks"): time.sleep(pause)\n    return open_(self, req, *a, **k)\n'
      + 'if pause: urllib.request.OpenerDirector.open = slow\n'
      + 'sys.argv = sys.argv[1:]\nrunpy.run_path(sys.argv[0], run_name="__main__")\n';
    const child = spawn('python3', ['-u', '-c', wrapper, ...args], { cwd: IUA });
    let stdout = '', stderr = '', partial = '';
    child.stdout.on('data', data => {
      stdout += data;
      if (!onLine) return;
      const parts = (partial + data).split('\n');
      partial = parts.pop();
      parts.forEach(onLine);
    });
    child.stderr.on('data', data => { stderr += data; });
    child.on('error', error => resolve({ status: null, stdout, stderr: stderr + String(error) }));
    child.on('close', status => resolve({ status, stdout, stderr }));
  });
}

/**
 * With the log open: run the client, and read the dialog every two seconds until the client is done and the
 * session has ended. Nothing touches the page in between, so what appears in the dialog, ITB put there.
 */
async function runClientWatchingTheLog(page, args) {
  await openLog(page);
  const before = progressEntries(await logLines(page)).length;
  console.log(`"View log" is open: ${before} progress entries before the client runs`);
  await caption(page, 'The session log stays open. (B) reports what it sees while the client runs.', 3);
  const side = await liveTerminal(page, `python3 iua-client.py all --issuer <issuer> --client-id ${CLIENT} ...`,
    { title: "The vendor's terminal: the client under test", omit: /^\d+\. the access token/ });
  await caption(page, 'Left: the vendor runs the client. Right: ITB\'s session log, where (B) reports each request it sees.', 0);
  let client = null;
  runClient(args, { onLine: side.push, pause: VIDEO ? 2.5 : 0 }).then(done => { client = done; });
  const samples = [];
  let entries = [];
  for (let i = 0; i < 90; i++) {
    for (let k = 0; k < 4; k++) { await page.waitForTimeout(500); await side.flush(); }
    const over = await ended(page);
    entries = progressEntries(await logLines(page));
    samples.push({ count: entries.length, over });
    if (samples.length === 1 || entries.length !== samples[samples.length - 2].count) {
      console.log(`  after ${2 * (i + 1)} s: ${entries.length} progress entries${over ? ' (the session has ended)' : ''}`);
    }
    if (client && over) break;
  }
  if (!client) fail('iua-client.py has not ended after 180 s');
  await side.flush();
  await caption(page, 'The client\'s requests on the left, (B)\'s view of them on the right: metadata, basic token, JWK Set, extended token, then its grading: 21 checks, 21 PASS.', 9);
  await side.close();
  await shot(page, 'iua-progress-log');
  fs.writeFileSync(path.join(OUT, 'iua-progress-log.txt'), entries.map(e => `[${e.label}] ${e.text}`).join('\n') + '\n');
  await closeLog(page);

  // 1. entries arrived while the dialog was open and the session ran
  const live = samples.filter(sample => !sample.over).map(sample => sample.count);
  const grew = live.length > 0 && Math.max(...live) > before;
  console.log(`progress entries in the open log: ${entries.length} at the end, ${live.length ? Math.max(...live) : 0} `
    + `before the session ended, ${before} before the client ran (itb/out/ui/iua-progress-log.txt)`);
  if (!grew) fail('no progress entry appeared in the open session log before the session ended');
  // 2. the first entry of each named step, in the order given
  if (PROGRESS_STEPS.length === 0) {
    console.log('ITB_UI_PROGRESS_STEPS is not set: the order of the steps was not checked');
  } else {
    let last = -1;
    for (const step of PROGRESS_STEPS) {
      const at = entries.findIndex(entry => entry.text === step || entry.text.startsWith(step + ' - '));
      if (at < 0) fail(`no progress entry of the step '${step}' in the session log`);
      if (at < last) fail(`the first entry of the step '${step}' (entry ${at + 1}) comes before that of the step named before it`);
      console.log(`  step '${step}': first entry ${at + 1}`);
      last = at;
    }
    console.log(`ok  the first entries of ${PROGRESS_STEPS.length} steps come in the order given`);
  }
  return client;
}

credentials();   // exit before anything else when there is no password
if (!fs.existsSync(path.join(IUA, 'iua-client.py'))) fail(`no iua-client.py in '${IUA}': set CH_IUA_SIMULATOR to a checkout of ch-iua-simulator`);
if (!fs.existsSync(`${WORK}/${CLIENT}-jwks.json`)) fail(`no ${WORK}/${CLIENT}-jwks.json: (B) writes it when it starts; set IUA_AS_SIM_WORK`);
const jwks = JSON.stringify(JSON.parse(fs.readFileSync(`${WORK}/${CLIENT}-jwks.json`, 'utf8')), null, 2);

const { browser, page } = await open();
try {
  await caption(page, 'Part 2: the ch-iua simulator (B) plays the Authorization Server and grades the vendor\'s Authorization Client (ITI-71).', 5);
  await openTest(page, NAME);
  await shot(page, 'iua-0-before');
  await caption(page, 'This test case needs a person: onboard the client, read (B)\'s instructions, run the client. Press Start.', 5);
  await page.click('button:has-text("Start")');

  // the onboarding dialog: client_id and public JWK Set
  await fillDialog(page, [{ label: 'client_id of your Authorization Client', value: CLIENT },
    { label: 'Its public JWK Set', value: jwks }], { submit: false });
  await shot(page, 'iua-1-onboarding');
  await caption(page, 'Onboarding: the client_id and the public JWK Set of the client under test. ITB passes them to (B) when it sets up the simulation.', 5);
  await page.click('.modal-footer button:has-text("Submit")');

  // the acknowledgement dialog; (B)'s instructions are behind the view (magnifier) button
  await page.locator('.modal-content:has-text("instructions")').waitFor({ timeout: 30000 });
  await page.waitForTimeout(1500);
  await shot(page, 'iua-2-acknowledge');
  await caption(page, '(B) has set up a session for this client. Its instructions are behind the magnifier.', 4);
  await page.locator('.modal-content button:has(.fa-magnifying-glass)').first().click();
  await page.waitForTimeout(2000);
  await shot(page, 'iua-3-instructions');
  await caption(page, '(B)\'s instructions: the issuer of this session and what the client has to do. Configure the client with this issuer.', 6);
  const instruction = await page.locator('.modal-content').last().innerText();
  fs.writeFileSync(path.join(OUT, 'iua-instruction.txt'), instruction);
  const issuer = (/\(issuer (\S+);/.exec(instruction) || [])[1];
  if (!issuer) fail('no issuer in the instructions (itb/out/ui/iua-instruction.txt)');
  console.log('issuer from the instructions: ' + issuer);

  // close the instructions, then the acknowledgement: ITB resumes the simulation and (B) waits for the client
  await page.locator('.modal-content').last().locator('.modal-footer button:has-text("Close")').click();
  await page.waitForTimeout(1000);
  await page.locator('.modal-footer button:has-text("Close")').click();
  await page.waitForTimeout(2500);
  await shot(page, 'iua-4-waiting');
  await caption(page, 'Acknowledged: ITB resumes the simulation. Now (B) waits for the client, and ITB waits for (B)\'s report.', 5);
  await caption(page, 'The vendor runs the client now (here: iua-client.py). An HCP logs in at the identity provider, and the client requests two tokens from (B).', 2);

  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'iua-ui-'));
  const args = ['iua-client.py', 'all', '--issuer', issuer, '--resource', issuer + '/fhir',
    '--client-id', CLIENT, '--client-key', `${WORK}/${CLIENT}-key.pem`, '--client-jwks', `${WORK}/${CLIENT}-jwks.json`,
    '--dir', dir];
  const client = PROGRESS ? await runClientWatchingTheLog(page, args)
    : spawnSync('python3', args, { cwd: IUA, encoding: 'utf8' });
  fs.writeFileSync(path.join(OUT, 'iua-client.log'), (client.stdout || '') + (client.stderr || ''));
  fs.rmSync(dir, { recursive: true, force: true });
  console.log('iua-client.py all: exit ' + client.status);
  if (!PROGRESS) await caption(page, 'The vendor\'s own terminal: what the client sent to (B), and (B)\'s answers.', 1);
  if (!PROGRESS) await terminal(page, `python3 iua-client.py all --issuer ${issuer} --client-id ${CLIENT} ...`,
    (client.stdout || '') + (client.stderr || ''), { title: "The vendor's terminal: the Authorization Client under test (iua-client.py)",
      omit: /^\d+\. the access token/ });

  await caption(page, 'These are the client\'s requests. (B) grades each one against the CH IUA requirements; its verdict follows in the report.', 5);
  await finished(page, 120);
  await shot(page, 'iua-5-finished');
  await caption(page, 'Finished: every step is green. Open the report of "Wait for (B)\'s grading report".', 4);
  const { outcome, session } = await result(page);
  await reveal(page);
  const { text, dialog } = await stepReport(page, "Wait for (B)'s grading report");
  await shot(page, 'iua-6-report');
  await caption(page, '(B)\'s verdict: PASSED, with the checks it graded for this sequence.', 6);
  await reportDetails(page, dialog, 'The whole SimulationReport of (B): every requirement it graded, with the evidence from the client\'s requests.');
  const line = (/ch-iua HCP Token Request - \w+ - [^\n]*/.exec(text) || [''])[0];
  const passed = /ch-iua HCP Token Request - PASSED/.test(text);
  console.log(`${NAME}: ${outcome} (session ${session}); the report step: ${line || 'no line of (B)'}`);
  if (outcome !== 'SUCCESS' || !passed) {
    console.log(text.slice(0, 2000));
    fail(`${NAME}: expected SUCCESS with (B)'s sequence PASSED`);
  }
  console.log(`ok  ${NAME}: SUCCESS, expected SUCCESS`);
} finally {
  await browser.close();
}
