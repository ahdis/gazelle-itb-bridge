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

/** A browser, a fresh context without stored state, and a page that is logged in. */
export async function open() {
  const { user, password } = credentials();
  fs.mkdirSync(OUT, { recursive: true });
  const browser = await chromium.launch({ headless: !process.env.ITB_UI_HEADED });
  const context = await browser.newContext({ viewport: { width: 1400, height: 900 } });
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

function escapeRegExp(text) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

export function fail(message) {
  console.error('!!  ' + message);
  process.exit(1);
}
