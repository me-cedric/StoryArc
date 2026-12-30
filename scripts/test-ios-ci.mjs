#!/usr/bin/env node
// Runs the iOS UI tests that CI can actually prove something with, and keeps that list honest.
//
// **Why a list at all.** `StoryArcUITests` holds 202 tests and 181 of them are *captures*:
// walks that photograph a screen so a design change can be read. They are a local tool. On a
// GitHub runner they take about two hours, they attach their screenshots to a result bundle
// nobody downloads, and several of them cannot pass there at all — they want the 226-file
// corpus, a Kavita mock on port 5001, or an OPDS mock on 4444, and a runner has none of those.
//
// Measured on 2026-09-12: the `iOS` workflow had not gone green once in its last twenty runs.
// Every run was either a two-hour failure or a cancellation by the next push, because the job
// outlived the interval between commits. Six tests failed, all six for a missing fixture
// rather than for a defect.
//
// So CI runs the audits and the behaviour walks — the 21 tests that assert something about the
// app rather than photograph it — and the captures stay where they belong, behind
// `pnpm capture:ios` on a machine with the fixtures. `--check` prints both counts, so the
// numbers in this paragraph can be re-measured rather than believed.
//
// **The list drifts, so `--check` exists.** A new audit class that nobody adds here would
// silently not run in CI, which is the failure mode this file would otherwise introduce. The
// check reads every test method in `apps/ios/UITests`, calls anything named `testCapture…` a
// capture, and demands that every other test is either in `RUN` or in `EXCLUDED` with a
// reason. `pnpm lint` runs it, so the decision is forced at the moment a test is added.
//
// Usage:
//   node scripts/test-ios-ci.mjs             run them
//   node scripts/test-ios-ci.mjs --check     prove the list still covers every non-capture test
//   node scripts/test-ios-ci.mjs --list      print what would run

import { execFileSync } from 'node:child_process'
import { mkdirSync, readFileSync, readdirSync, rmSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const SUITE = 'StoryArcUITests'

/**
 * What CI runs. A class name runs every test in it; a `Class/test` runs the one.
 *
 * Whole classes where every test asserts, single tests where the class is otherwise captures.
 */
const RUN = [
  // Apple's own `performAccessibilityAudit` on seven screens: contrast, clipped text, hit
  // regions, missing descriptions. This is the job's reason to exist.
  'AccessibilityAuditTests',
  // The same audit on the player's six surfaces, plus two behaviours a sheet has to keep.
  'PlayerAuditTests',
  // The compact bar over a title too long for it: announced whole, audited, and photographed.
  // Needs only the seeded download, like `PlayerAuditTests`.
  'PlayerBarLongTitleTests',
  // The same audit on both readers.
  'ReaderAuditTests',
  // The audit over the screen catalogue, where a small target, a missing description and
  // contrast under the floor fail. A screen a runner cannot show is skipped. Two tests prove
  // the gate fails a 30 point target and faint text. It is in OWN_STEP below.
  'CatalogueAuditTests',
  // The round trip `reading-progress` calls the app's most consequential behaviour: read,
  // close, relaunch, reopen, same page.
  'ReadingContinuityUITests',
  // A notice that has to outlive six seconds, which only a running app can say.
  'SkippedNoticeTests',
  // Home's Shelves row lands on the Library tab on the first tap after launch, when the
  // same tap creates that tab.
  'ShelvesFromHomeTests',
  // An audiobook reopens at its part after the app is killed. Needs only the seeded Sea Room.
  'AudiobookResumeTests',
  // Two assertions that live inside capture classes.
  'ScreenshotTests/testTheInertCapsuleIsDimmerThanTheLiveOne',
  'SweepSearchTests/testSearchOffersAFieldToTypeIn',
]

/**
 * Entries of RUN that CI runs in a step of their own, with `--only`, after the other entries.
 *
 * The catalogue audit needs the corpus that `scripts/corpus.mjs` writes. Four of its screens
 * open "Fine Print", "Harbour Lights 01" or an EPUB from it, and the skipped notice (18) needs
 * its two files that cannot be opened. The corpus goes on the device after
 * the other entries have run, so they keep the device they were written against.
 * `pnpm test:ios:audit` runs the same step on a local simulator.
 */
const OWN_STEP = new Set(['CatalogueAuditTests'])

/**
 * Non-capture tests CI deliberately does not run, and why.
 *
 * Each one needs something a runner does not have. A reason, not a name, because the next
 * reader has to be able to tell a deliberate exclusion from a forgotten one.
 */
const LARGEST_TEXT = 'They assert the largest-text gate (docs/design.md section 10) and took a frame until 2026-10-08. They have not passed on a runner yet: a local run on 2026-10-08 could not launch the simulator under load. Move them to RUN after one green run.'

const CORPUS_VOICE = 'Starts read-aloud in an EPUB from the shared corpus (Harbour Lights 01 or One Sentence), which `scripts/corpus.mjs` writes and a runner does not have.'
const WAVE5_SETUP = 'Capture setup for the wave 5 frames. It reads or shelves books from the shared corpus, which `scripts/corpus.mjs` writes and a runner does not have, and it leaves state for the captures that follow it.'

const WAVE6_SYNC = 'Capture setup for the wave 6 sync frames. It needs a writable SMB share (`scripts/smb-server.sh --writable`) and comics from the shared corpus, which a runner does not have, and it leaves state for the captures that follow it.'

const EXCLUDED = {
  'SweepWave6Tests/testSetupQuiet': WAVE6_SYNC,
  'SweepWave6Tests/testSyncOnly': WAVE6_SYNC,
  'SweepWave6Tests/testReadOffline': WAVE6_SYNC,
  'ReadAloudShellTests/testTheVoiceCarriesOnAfterTheReaderCloses': CORPUS_VOICE,
  'ReadAloudShellTests/testTheShellReservesNothingWithoutASession': CORPUS_VOICE,
  'ReadAloudShellTests/testTheEndOfThePublicationWithdrawsTheVoice': CORPUS_VOICE,
  'SweepWave5HomeTests/testSetupPale': WAVE5_SETUP,
  'SweepWave5HomeTests/testSetupFinishNoNext': WAVE5_SETUP,
  'SweepWave5HomeTests/testSetupFinishAndNext': WAVE5_SETUP,
  'SweepWave5HomeTests/testTapFinish': WAVE5_SETUP,
  'SweepWave5ShelvesTests/testSetupShelves': WAVE5_SETUP,
  'ScreenshotTests/testLibrarySelectingEmptyAtLargestText': LARGEST_TEXT,
  'ScreenshotTests/testLibrarySelectingAtLargestText': LARGEST_TEXT,
  'ScreenshotTests/testWhatsNewKeepsItsActionReachableAtLargestText': LARGEST_TEXT,
  'SweepSourcesTests/testNeverReachedNoticeAtLargestText': LARGEST_TEXT,
  'FolderPickTests/testPickingAFolderAddsItAsAFolder':
    'Picks the `Corpus` folder that `scripts/corpus.mjs` writes into the app\'s Documents, from the system picker, which a runner does not have. Run it on a local simulator with the corpus: `-only-testing:StoryArcUITests/FolderPickTests`.',
  'PlayerDamageTests/testACutShortBookStatesTheLossWhereItEnds':
    'Plays a six-second truncated file to its end with the full player open, so it has to open the player inside that window. Measured at 25 seconds a run on a local simulator; a loaded runner can miss the window and fail for the clock rather than for a defect. The rule it walks is held on the host by `PlayerLastFinishedTests`, `PlaybackTimelineTests` and `PlayerFinishedDamageTests`.',
  'ReadAloudPlayerTests/testTheVoiceBarIsReadInOrderAndTakesNoFocus':
    'Starts read-aloud inside an EPUB from the shared corpus, which `scripts/corpus.mjs` writes and a runner does not have. The walk skips there, which would pass for nothing.',
  'ThemeAxisResetUITests/testTheReadingPositionSurvivesAnAxisChangeAndItsReset':
    'Opens `Fixture Publication` or `The Long Field` from the shared corpus, which `scripts/corpus.mjs` writes and a runner does not have, and takes about 140 seconds. With no reflowable book it fails to open one, which says nothing about the reset. Run it on a local simulator with the corpus.',
  'ThemeAxisResetUITests/testALongPressOnTheThumbResetsTheAxis':
    'Opens a reflowable book from the shared corpus, which `scripts/corpus.mjs` writes and a runner does not have. With no reflowable book it fails to open one, which says nothing about the reset. `SliderLongPressTests` holds the press rule on the host. Run it on a local simulator with the corpus.',
  'AddMockKavitaTests/testAddTheMockServer':
    'Adds the mock Kavita server through the real form. It needs `node scripts/kavita-server.mjs --port 5001` running, which a runner does not start. It is capture setup: the source it adds is what the Shelves captures photograph.',
  'SweepLibraryTests/testTheIndexIsOneScrubber':
    'Drags the A to Z rail on a shelf long enough to show it, which needs the shared corpus that `scripts/corpus.mjs` writes and a runner does not have. The walk skips there, which would pass for nothing. `LibraryRailTests` and `HitRegionTests` hold the rail on the host.',
  'AppIconCaptureTests/testZZRestoreTheDefaultIcon':
    'Puts the alternate app icon back after the five icon captures. With no captures to clean up after, it has nothing to do.',
}

const argv = process.argv.slice(2)

/**
 * Every `XCTestCase` in the UI-test target, with the tests it declares.
 *
 * Two passes, because a test case's tests are not all in the file that declares it:
 * `LibrarySelectionCapture.swift` and `SkippedNoticeCapture.swift` are both
 * `extension ScreenshotTests`, written that way because `ScreenshotTests.swift` was one line
 * under the 400-line cap. A one-pass reader attributes those tests to a class that does not
 * exist, which is what the first version of this did.
 */
function classes() {
  const directory = join(ROOT, 'apps/ios/UITests')
  const files = readdirSync(directory)
    .filter((name) => name.endsWith('.swift'))
    .map((name) => [name, readFileSync(join(directory, name), 'utf8')])

  const found = new Map()
  for (const [name, text] of files) {
    for (const line of text.split('\n')) {
      const declared = /^\s*(?:final\s+)?class\s+([A-Za-z0-9_]+)\s*:\s*XCTestCase/.exec(line)
      if (declared) found.set(declared[1], { file: name, tests: [] })
    }
  }

  for (const [name, text] of files) {
    let current = null
    for (const line of text.split('\n')) {
      const opened = /^\s*(?:(?:final\s+)?class|extension)\s+([A-Za-z0-9_]+)\b/.exec(line)
      // A type this file opens that is not a test case — a helper struct, an enum of
      // fixtures — takes `current` away, so its methods are not read as tests.
      if (opened) current = found.has(opened[1]) ? opened[1] : null
      const test = /^\s*func\s+(test[A-Za-z0-9_]*)\s*\(/.exec(line)
      if (test && current) found.get(current).tests.push(test[1])
    }
  }
  return found
}

if (argv.includes('--check')) {
  const declared = classes()
  const wholeClasses = new Set(RUN.filter((entry) => !entry.includes('/')))
  const singleTests = new Set(RUN.filter((entry) => entry.includes('/')))
  const problems = []

  for (const name of wholeClasses) {
    if (!declared.has(name)) problems.push(`${name} is in the CI list and no such class exists.`)
  }
  for (const identifier of [...singleTests, ...Object.keys(EXCLUDED)]) {
    const [name, test] = identifier.split('/')
    const entry = declared.get(name)
    if (!entry) problems.push(`${identifier} names a class that does not exist.`)
    else if (!entry.tests.includes(test)) problems.push(`${identifier} names a test ${name} does not declare.`)
  }

  for (const [name, { file, tests }] of declared) {
    if (wholeClasses.has(name)) continue
    for (const test of tests) {
      if (test.startsWith('testCapture')) continue
      const identifier = `${name}/${test}`
      if (singleTests.has(identifier) || EXCLUDED[identifier]) continue
      problems.push(
        `${identifier} (${file}) asserts something and CI does not run it. `
          + 'Add it to RUN, or to EXCLUDED with the reason a runner cannot.'
      )
    }
  }

  if (problems.length) {
    console.error('test-ios-ci: the CI list no longer covers what it claims.')
    for (const problem of problems) console.error(`  ${problem}`)
    process.exit(1)
  }
  const count = [...declared].reduce((total, [, entry]) => total + entry.tests.length, 0)
  const runs = [...declared].reduce(
    (total, [name, entry]) =>
      total + (wholeClasses.has(name) ? entry.tests.length : entry.tests.filter((test) => singleTests.has(`${name}/${test}`)).length),
    0
  )
  console.log(`test-ios-ci: ${runs} of ${count} UI tests run in CI; the rest are captures or excluded with a reason.`)
  process.exit(0)
}

// `--only <entry>` runs one entry of RUN. Without it, every entry runs except those in
// OWN_STEP, which CI runs in a step of their own. `--device <udid>` picks the simulator; the
// default name is ambiguous on a Mac with more than one iOS runtime.
const valueOf = (flag) => (argv.includes(flag) ? argv[argv.indexOf(flag) + 1] : null)
const picked = valueOf('--only')
if (picked && !RUN.includes(picked)) {
  console.error(`test-ios-ci: ${picked} is not in RUN.`)
  process.exit(1)
}
const entries = picked ? [picked] : RUN.filter((entry) => !OWN_STEP.has(entry))
const device = valueOf('--device')
const destination = device ? `platform=iOS Simulator,id=${device}` : 'platform=iOS Simulator,name=iPhone 17 Pro'
const only = entries.flatMap((entry) => ['-only-testing:' + `${SUITE}/${entry}`])

if (argv.includes('--list')) {
  console.log(only.join('\n'))
  process.exit(0)
}

// `xcodebuild` refuses to write a result bundle over an existing one — it stops at once with
// `error: Existing file at -resultBundlePath` and runs no test. The script this replaced
// cleared the path on every run for that reason, and leaving it out made every second run in
// one tree fail for a reason that has nothing to do with the app.
const bundle = join(ROOT, '.build/xcresult/ui.xcresult')
mkdirSync(dirname(bundle), { recursive: true })
rmSync(bundle, { recursive: true, force: true })

try {
  execFileSync(
    'xcodebuild',
    [
      'test-without-building',
      '-project', 'StoryArc.xcodeproj',
      '-scheme', 'StoryArc',
      '-destination', destination,
      '-derivedDataPath', '../../.build/ios-ui',
      ...only,
      // For the reason `test:ios:epub` gives: a failing run otherwise spends ten minutes
      // collecting a simulator diagnostic nobody reads.
      '-collect-test-diagnostics', 'never',
      '-resultBundlePath', '../../.build/xcresult/ui.xcresult',
      '-quiet',
    ],
    { cwd: join(ROOT, 'apps/ios'), stdio: 'inherit' }
  )
} catch (error) {
  // The child has already printed why. A Node stack trace on top of it buries the one line
  // that names the failing test, which is what a reader came here for.
  process.exit(error.status ?? 1)
}
