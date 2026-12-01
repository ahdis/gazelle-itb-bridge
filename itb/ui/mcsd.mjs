// The walkthrough, part 1: a vendor runs "mCSD ITI-130 Directory" in ITB's user interface. No interaction: press
// Start, wait, read the simulator's report. Expected: SUCCESS, and ITI-130 PASSED in the report step.
//
//   ITB_VENDOR_PASSWORD=... node itb/ui/mcsd.mjs
//
// Needs what run-mcsd.sh needs (the adapter, the mCSD simulator, the Directory on 8649). Exit 0 only if the
// test case succeeded. Screenshots: itb/out/ui/mcsd-*.png.
import { open, openTest, finished, stepReport, result, shot, fail, caption, reveal, reportDetails } from './lib.mjs';

const NAME = 'mCSD ITI-130 Directory';
const { browser, page } = await open();
try {
  await caption(page, 'Part 1: a vendor runs the Gazelle mCSD simulator from ITB. The simulator plays the Data Source and grades the vendor\'s Directory.', 5);
  await openTest(page, NAME);
  await shot(page, 'mcsd-1-before');
  await caption(page, 'Three steps: ITB sets up the simulation through gazelle-itb-bridge, waits for the simulator\'s report, and checks that it PASSED.', 5);
  await caption(page, 'Press Start. Nothing else to do: the simulator sends its ITI-130 feeds to the Directory and grades the answers.', 4);
  await page.click('button:has-text("Start")');
  await finished(page, 90);
  await shot(page, 'mcsd-2-finished');
  await caption(page, 'Finished: every step is green. Open the report of "Wait for the simulator\'s report".', 4);
  const { outcome, session } = await result(page);
  await reveal(page);
  const { text, dialog } = await stepReport(page, "Wait for the simulator's report");
  await shot(page, 'mcsd-3-report');
  await caption(page, 'The simulator\'s verdict: PASSED, one line per ITI-130 transaction it graded. The magnifier shows the whole SimulationReport.', 6);
  await reportDetails(page, dialog, 'The whole SimulationReport of the mCSD simulator: each ITI-130 transaction, the assertions it checked, and their results.');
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
