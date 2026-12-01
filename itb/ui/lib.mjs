// Shared by the walkthrough scripts: log in to ITB's user interface as a vendor, find a test case by its name,
// start it, and read how it ended. Written against ITB 1.30.0.
//
// The password comes from the environment and goes nowhere but into the login form: it is not printed, not
// written to a file, and the browser's session is not stored. Each script logs in again in a fresh context.
import { chromium } from 'playwright';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));

export const ITB_URL = (process.env.ITB_URL || 'http://localhost:9000').replace(/\/$/, '');
// screenshots and logs: in the directory git ignores
export const OUT = process.env.ITB_UI_OUT || path.join(here, '..', 'out', 'ui');
// the specification the conformance statement is for, as setup-itb.sh names it
export const SPECIFICATION = process.env.ITB_UI_SPECIFICATION || '';

/** The vendor's credentials, or exit 2 before anything is opened or written. */
export function credentials() {
  const password = process.env.ITB_VENDOR_PASSWORD;
  if (!password) {
    console.error('ITB_VENDOR_PASSWORD is not set: the password of the vendor user (ITB_VENDOR_USER, default '
      + 'vendor@example.org). Give it in the environment of this command only; nothing was opened or written.');
    process.exit(2);
  }
  return { user: process.env.ITB_VENDOR_USER || 'vendor@example.org', password };
}

/**
 * ITB_UI_VIDEO=<directory>: record the walkthrough as a video (.webm, one per run) in that directory, at a pace a
 * viewer can follow, with a caption at each step. Without it, captions are no-ops and the run is as fast as before.
 */
export const VIDEO = process.env.ITB_UI_VIDEO || '';

/** In video mode: show a caption at the bottom of the page and pause so that it can be read. */
export async function caption(page, text, seconds = 4) {
  if (!VIDEO) return;
  await page.evaluate(text => {
    let el = document.getElementById('walkthrough-caption');
    if (!el) {
      el = document.createElement('div');
      el.id = 'walkthrough-caption';
      el.style.cssText = 'position:fixed;left:50%;bottom:24px;transform:translateX(-50%);max-width:1100px;z-index:100000;'
        + 'background:rgba(20,24,32,.88);color:#fff;font:500 20px/1.4 system-ui,sans-serif;padding:12px 20px;'
        + 'border-radius:8px;box-shadow:0 4px 16px rgba(0,0,0,.35);pointer-events:none;text-align:center';
      document.body.appendChild(el);
    }
    el.textContent = text;
    el.style.display = text ? 'block' : 'none';
  }, text);
  await page.waitForTimeout(seconds * 1000);
}

/** In video mode: scroll slowly to the bottom of the page, so that every step of the diagram is seen, and back. */
export async function reveal(page) {
  if (!VIDEO) return;
  const height = await page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight);
  for (let y = 0; y <= height; y += 60) { await page.evaluate(y => window.scrollTo(0, y), y); await page.waitForTimeout(80); }
  await page.waitForTimeout(2000);
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.waitForTimeout(500);
}

/**
 * In video mode: open the simulator's whole SimulationReport (the magnifier on the row "report" of an open step
 * report), scroll through it, and close it again.
 */
export async function reportDetails(page, dialog, text) {
  if (!VIDEO) return;
  const row = dialog.locator('.row, tr, div').filter({ hasText: /^\s*report\s*$/ }).first();
  let button = row.locator('button:has(.fa-magnifying-glass)');
  if (!(await button.count())) button = dialog.locator('button:has(.fa-magnifying-glass)').last();
  await button.first().click();
  await page.waitForTimeout(1500);
  await caption(page, text, 4);
  const view = page.locator('.modal-content').last();
  const box = await view.boundingBox();
  if (box) {
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    for (let i = 0; i < 30; i++) { await page.mouse.wheel(0, 120); await page.waitForTimeout(250); }
  }
  await page.waitForTimeout(1500);
  await view.locator('.modal-footer button:has-text("Close")').first().click();
  await page.waitForTimeout(800);
}

/**
 * In video mode: a terminal panel over the page that replays what a command printed, line by line, so that what
 * happens outside the browser is seen too. Long lines are cut, JSON and token bodies are left out.
 */
export async function terminal(page, command, output, { title = 'terminal', delay = 260, omit = null } = {}) {
  if (!VIDEO) return;
  // omit: a pattern for headings whose section is left out (with the lines up to the next heading)
  let skipping = false;
  const kept = output.split('\n').filter(l => {
    if (/^\d+\. /.test(l)) skipping = !!(omit && omit.test(l));
    return !skipping;
  });
  const lines = kept.filter(l => /^\d+\. |^   [A-Za-z]/.test(l) && !/^   (eyJ|grant_type=)/.test(l))
    .map(l => l.length > 150 ? l.slice(0, 147) + '…' : l);
  // A command may number kinds of steps rather than count them (iua-client.py repeats 3. to 5. for its second
  // token): the replay counts the headings through, with a blank line before each.
  let step = 0;
  const shown = [];
  for (const l of lines) {
    if (/^\d+\. /.test(l)) { if (step) shown.push(''); shown.push(`${++step}. ` + l.replace(/^\d+\. /, '')); }
    else shown.push(l);
  }
  await page.evaluate(({ title, command }) => {
    const el = document.createElement('div');
    el.id = 'walkthrough-terminal';
    el.style.cssText = 'position:fixed;left:40px;right:40px;top:90px;bottom:110px;z-index:99999;background:#111418;'
      + 'color:#d6dde6;font:13px/1.45 ui-monospace,Menlo,monospace;border-radius:10px;box-shadow:0 8px 32px rgba(0,0,0,.5);'
      + 'display:flex;flex-direction:column;overflow:hidden';
    el.innerHTML = '<div style="background:#2a2f37;color:#aab3bf;padding:6px 12px;font:600 13px system-ui">' + title
      + '</div><pre id="walkthrough-terminal-body" style="margin:0;padding:12px 16px;overflow:hidden;flex:1;white-space:pre-wrap"></pre>';
    document.body.appendChild(el);
    el.querySelector('pre').textContent = '$ ' + command + '\n';
  }, { title, command });
  for (const line of shown) {
    await page.evaluate(line => {
      const pre = document.getElementById('walkthrough-terminal-body');
      const span = document.createElement('span');
      span.textContent = line + '\n';
      if (/^\d+\. /.test(line)) span.style.color = '#7cc4ff';
      if (/^\s+PASS/.test(line)) span.style.color = '#7ee787';
      if (/^\s+FAIL/.test(line)) span.style.color = '#ff7b72';
      pre.appendChild(span);
      pre.scrollTop = pre.scrollHeight;
    }, line);
    await page.waitForTimeout(/^\d+\. /.test(line) ? delay * 4 : delay);
  }
  await page.waitForTimeout(2500);
  await page.evaluate(() => document.getElementById('walkthrough-terminal')?.remove());
}

/**
 * In video mode: a terminal panel on the left half of the page that shows a command's output as it comes, next to
 * ITB's session log, which is moved to the right half. push(line) shows one line of the output (filtered as in
 * terminal(): headings counted through, sections matching omit left out, JSON and token bodies left out, long
 * lines cut); close() removes the panel and puts the log back.
 */
export async function liveTerminal(page, command, { title = 'terminal', omit = null, width = 640 } = {}) {
  if (!VIDEO) return { push() {}, async flush() {}, async close() {} };
  await page.evaluate(({ title, command, width }) => {
    const style = document.createElement('style');
    style.id = 'walkthrough-side-by-side';
    style.textContent = 'app-session-log-modal, .modal-dialog:has(app-session-log-modal) { }'
      + ' .modal-dialog:has(app-session-log-modal) { margin: 40px 12px 0 auto !important; max-width: ' + (1400 - width - 40) + 'px !important; }'
      + ' .modal-backdrop { opacity: .25 !important; }';
    document.head.appendChild(style);
    const el = document.createElement('div');
    el.id = 'walkthrough-terminal';
    el.style.cssText = 'position:fixed;left:12px;width:' + width + 'px;top:40px;bottom:110px;z-index:99999;background:#111418;'
      + 'color:#d6dde6;font:12px/1.45 ui-monospace,Menlo,monospace;border-radius:10px;box-shadow:0 8px 32px rgba(0,0,0,.5);'
      + 'display:flex;flex-direction:column;overflow:hidden';
    el.innerHTML = '<div style="background:#2a2f37;color:#aab3bf;padding:6px 12px;font:600 13px system-ui">' + title
      + '</div><pre id="walkthrough-terminal-body" style="margin:0;padding:10px 12px;overflow:hidden;flex:1;white-space:pre"></pre>';
    document.body.appendChild(el);
    el.querySelector('pre').textContent = '$ ' + command + '\n';
  }, { title, command, width });
  let step = 0, skipping = false;
  const pending = [];
  const push = raw => {
    if (/^\d+\. /.test(raw)) skipping = !!(omit && omit.test(raw));
    if (skipping || !/^\d+\. |^   [A-Za-z]/.test(raw) || /^   (eyJ|grant_type=)/.test(raw)) return;
    let line = raw.length > 100 ? raw.slice(0, 97) + '…' : raw;
    if (/^\d+\. /.test(line)) { if (step) pending.push(''); line = `${++step}. ` + line.replace(/^\d+\. /, ''); }
    pending.push(line);
  };
  const flush = async () => {
    while (pending.length) {
      const line = pending.shift();
      await page.evaluate(line => {
        const pre = document.getElementById('walkthrough-terminal-body');
        if (!pre) return;
        const span = document.createElement('span');
        span.textContent = line + '\n';
        if (/^\d+\. /.test(line)) span.style.color = '#7cc4ff';
        pre.appendChild(span);
        pre.scrollTop = pre.scrollHeight;
      }, line);
    }
  };
  const close = async () => {
    await flush();
    await page.evaluate(() => { document.getElementById('walkthrough-terminal')?.remove(); document.getElementById('walkthrough-side-by-side')?.remove(); });
  };
  return { push, flush, close };
}

/** A browser, a fresh context without stored state, and a page that is logged in. */
export async function open() {
  const { user, password } = credentials();
  fs.mkdirSync(OUT, { recursive: true });
  const browser = await chromium.launch({ headless: !process.env.ITB_UI_HEADED, slowMo: VIDEO ? 250 : 0 });
  const viewport = VIDEO ? { width: 1400, height: 1050 } : { width: 1400, height: 900 };
  const context = await browser.newContext(VIDEO ? { viewport, recordVideo: { dir: VIDEO, size: viewport } } : { viewport });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);
  await page.goto(`${ITB_URL}/app#/login`);
  const inputs = page.locator('input:visible');
  await inputs.nth(0).waitFor();
  await inputs.nth(0).fill(user);
  await inputs.nth(1).fill(password);
  await page.click('button:has-text("Log in")');
  try {
    await page.waitForURL(url => !url.hash.includes('/login'), { timeout: 15000 });
  } catch {
    await browser.close();
    fail(`could not log in to ${ITB_URL} as ${user}`);
  }
  await page.waitForTimeout(1500);
  await tips(page);
  return { browser, page };
}

/** Close the usage tips ITB shows a new user, and ask not to see each again. */
export async function tips(page) {
  for (let i = 0; i < 3; i++) {
    const box = page.locator('#disableUsageTip');
    if (await box.count() && await box.isVisible()) {
      await box.check();
      await page.locator('.modal-footer button:has-text("Close")').click();
      await page.waitForTimeout(700);
    } else break;
  }
}

export async function shot(page, name) {
  await page.mouse.move(700, 880);   // off the buttons, so that no tooltip is in the picture
  await page.screenshot({ path: path.join(OUT, name + '.png') });
}

/**
 * Open the execution page of a test case, found by its name: My conformance statements (the second entry of the
 * side menu), the statement, the run button on the test case's row. ITB_UI_TEST_URL names the page directly, for an instance where the names
 * are not found.
 */
export async function openTest(page, name) {
  if (process.env.ITB_UI_TEST_URL) {
    await page.goto(process.env.ITB_UI_TEST_URL);
  } else {
    // the side menu shows icons only; the entry is found by where it leads
    await page.locator('a.menu-item-root[href*="/organisation/conformance/"]').click();
    await page.waitForTimeout(2000);
    await tips(page);
    // one statement per specification; with several, ITB_UI_SPECIFICATION names the one to open
    const statements = page.locator('a.item-header[href*="/actor/"]');
    const statement = SPECIFICATION ? statements.filter({ hasText: SPECIFICATION }).first() : statements.first();
    await statement.locator('.item-name').click();
    await page.waitForTimeout(2500);
    await tips(page);
    const testCase = page.locator('.testCaseName').filter({ hasText: new RegExp('^\\s*' + escapeRegExp(name) + '\\s*$') }).first();
    await testCase.waitFor({ state: 'attached' });
    if (!(await testCase.isVisible())) {   // its test suite is collapsed
      await testCase.locator('xpath=ancestor::div[contains(concat(" ", @class, " "), " testSuite ")][1]').locator('.testSuiteName').click();
      await page.waitForTimeout(1000);
    }
    await testCase.locator('xpath=ancestor::div[contains(concat(" ", @class, " "), " mainLine ")][1]').locator('button.btn-primary').click();
  }
  await page.waitForTimeout(3000);
  await tips(page);
  await page.locator('button:has-text("Start")').waitFor();
}

/**
 * Fill the fields of the open input dialog, each found by its label (a part of the request's description), and
 * submit it unless submit is false. fields: [{ label, value, secret }]. A text field or a text area is filled, a
 * selection is set to the option with that label. ITB 1.30.0 labels each field with <label for="input-<n>">.
 *
 * A secret is typed key by key: ITB's secret field is a text field that shows a bullet per character and builds
 * the value from the keystrokes, so a value set at once would not arrive. The helper then reads the field and
 * fails if it shows what was typed. It returns, per secret label, the type of field found.
 */
export async function fillDialog(page, fields, { submit = true } = {}) {
  const dialog = page.locator('.modal-content').last();
  await dialog.locator('label[for^="input-"]').first().waitFor({ timeout: 30000 });
  const secrets = {};
  for (const { label, value, secret = false } of fields) {
    const found = dialog.locator('label[for^="input-"]').filter({ hasText: label }).first();
    if (!(await found.count())) fail(`the dialog has no field labelled '${label}'`);
    const field = dialog.locator(`[id="${await found.getAttribute('for')}"]`).first();
    const tag = await field.evaluate(element => element.tagName.toLowerCase());
    if (tag === 'select') {
      await field.selectOption({ label: String(value) });
    } else if (secret) {
      const type = (await field.getAttribute('type')) || 'text';
      await field.click();
      await field.pressSequentially(String(value));
      const shown = await field.inputValue();
      if (type !== 'password' && (shown.includes(String(value)) || shown.length !== String(value).length)) {
        fail(`the field '${label}' shows what is typed, or did not take it (a field of type ${type})`);
      }
      secrets[label] = type === 'password' ? 'password' : `${type}, shown as ${shown.length} bullets`;
    } else {
      await field.fill(String(value));
    }
  }
  await page.waitForTimeout(500);
  if (submit) await dialog.locator('.modal-footer button:has-text("Submit")').click();
  return secrets;
}

/** Wait until the session has ended: its report can be downloaded. (Start stays disabled until Reset.) */
export async function finished(page, seconds) {
  const report = page.locator('button:has-text("Download report")').first();
  for (let i = 0; i < seconds / 1.5; i++) {
    await page.waitForTimeout(1500);
    if (await report.isEnabled()) {
      await page.waitForTimeout(1500);
      return;
    }
  }
  fail(`the test session has not ended after ${seconds} s`);
}

/** How the session ended, from the icon next to the test case's name, and the session's id as the page shows it. */
export async function result(page) {
  const icon = await page.locator('i.testsuite-progress-icon').first().getAttribute('class');
  const outcome = /test-case-success/.test(icon) ? 'SUCCESS' : /test-case-error/.test(icon) ? 'FAILURE' : 'UNDEFINED';
  const body = await page.locator('body').innerText();
  const session = (/Session\s+([0-9a-f-]{36})/.exec(body) || [])[1] || '';
  return { outcome, session };
}

/** The text of a step's report dialog, opened with the step's icon; the dialog is closed again. */
export async function stepReport(page, stepTitle) {
  await page.locator(`.title:has-text("${stepTitle}") .step-icon`).click();
  await page.waitForTimeout(2000);
  const dialog = page.locator('.modal-content').last();
  const text = await dialog.innerText();
  return { text, dialog };
}

/**
 * Open the session log of the running test ("View log" on the execution page) and leave it open. ITB appends to
 * this dialog while the session runs; the same dialog opened from the session dashboard does not refresh.
 */
export async function openLog(page) {
  await page.locator('button:has-text("View log")').first().click();
  await page.locator('app-session-log-modal').waitFor({ timeout: 15000 });
  await page.waitForTimeout(1000);
}

/**
 * The lines of the open session log. The dialog is an editor that draws only the lines in view, so the text is
 * taken from the editor itself, and from the page only if that is not there.
 */
export async function logLines(page) {
  const text = await page.evaluate(() => {
    const editor = document.querySelector('app-session-log-modal .CodeMirror');
    if (editor && editor.CodeMirror) return editor.CodeMirror.getValue();
    const dialog = document.querySelector('app-session-log-modal');
    return dialog ? dialog.innerText : '';
  });
  return text.split('\n').map(line => line.trimEnd()).filter(line => line.length > 0);
}

/**
 * The progress entries among log lines: those whose message begins with a simulator label, "[<label>] ", after
 * ITB's own "[<time>] <LEVEL> - ". Each as { label, text }, text being the line after the label.
 */
export function progressEntries(lines) {
  const entries = [];
  for (const line of lines) {
    const message = line.replace(/^\[[^\]]*\]\s+[A-Z]+\s+-\s+/, '');
    const match = /^\[([^\]]+)\] (.*)$/.exec(message);
    if (match && message !== line) entries.push({ label: match[1], text: match[2] });
  }
  return entries;
}

export async function closeLog(page) {
  await page.locator('app-session-log-modal .modal-footer button:has-text("Close")').first().click();
  await page.waitForTimeout(800);
}

/** Whether the session has ended: its report can be downloaded. */
export async function ended(page) {
  return page.locator('button:has-text("Download report")').first().isEnabled();
}

function escapeRegExp(text) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

export function fail(message) {
  console.error('!!  ' + message);
  process.exit(1);
}
