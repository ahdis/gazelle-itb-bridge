// The walkthrough, part 1: a vendor runs "mCSD ITI-130 Directory" in ITB's user interface. No interaction: press
// Start, wait, read the simulator's report. Expected: SUCCESS, and ITI-130 PASSED in the report step.
//
//   ITB_VENDOR_PASSWORD=... node itb/ui/mcsd.mjs
//
// Needs what run-mcsd.sh needs (the adapter, the mCSD simulator, the Directory on 8649). Exit 0 only if the
// test case succeeded. Screenshots: itb/out/ui/mcsd-*.png.
import { open, openTest, finished, stepReport, result, shot, fail } from './lib.mjs';

const NAME = 'mCSD ITI-130 Directory';
const { browser, page } = await open();
try {
  await openTest(page, NAME);
  await shot(page, 'mcsd-1-before');
  await page.click('button:has-text("Start")');
  await finished(page, 90);
  await shot(page, 'mcsd-2-finished');
  const { outcome, session } = await result(page);
  const { text } = await stepReport(page, "Wait for the simulator's report");
  await shot(page, 'mcsd-3-report');
  const passed = /ITI-130 - PASSED/.test(text) && !/FAILED/.test(text);
  console.log(`${NAME}: ${outcome} (session ${session}); the report step ${passed ? 'has ITI-130 PASSED' : 'does not show ITI-130 PASSED'}`);
  if (outcome !== 'SUCCESS' || !passed) {
    console.log(text.slice(0, 2000));
    fail(`${NAME}: expected SUCCESS with ITI-130 PASSED`);
  }
  console.log(`ok  ${NAME}: SUCCESS, expected SUCCESS`);
} finally {
  await browser.close();
}
