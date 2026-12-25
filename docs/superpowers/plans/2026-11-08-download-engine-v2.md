# Download Engine v2 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace Grab'it's fragile download pipeline with an engine where a started download never gets lost, survives app kill / reboot / network loss, pauses and resumes reliably, and where "completed" always means a verified local file.

**Architecture:** One `DownloadEngine` singleton owns every state transition (serialized by a `Mutex`), with Room as the source of truth. Pure, unit-tested helpers do the risky logic: error classification, progress maths, yt-dlp argument building, file naming. A thin "host" keeps the process alive: a user-initiated data-transfer `JobService` on API 34+, and a `dataSync` foreground service on API 26–33. Both call `engine.drain()`.

**Tech Stack:** Kotlin 2.0.21, Compose, Hilt, Room 2.6.1 (KSP), youtubedl-android 0.18.1 + FFmpeg, JobScheduler, JUnit4 + kotlinx-coroutines-test + Robolectric for tests.

**Spec:** `docs/superpowers/specs/2026-11-08-download-engine-design.md`. Read §6 before any task; section numbers below refer to it.

**Scope:** This plan covers the spec's §6.1–§6.13, the build/housekeeping part of §6.15, and §7. Two follow-up plans come after it: `…-i18n.md` (§6.14, FR/EN for the whole app) and `…-stabilization.md` (§6.16 plus the backup part of §6.15). Do not start them here.

## Global Constraints

- Build with JDK 21: `export JAVA_HOME=$HOME/.jdks/jdk-21.0.13+9 ANDROID_HOME=$HOME/Android/Sdk`. Gradle 8.11.1 does not run on the system JDK 25.
- minSdk 26, targetSdk 35, compileSdk 35. Do not change these.
- Keep the stack: Hilt, Room, DataStore, youtubedl-android, Media3. No new DI or DB library.
- The app must work without Google Play Services. Firebase stays (spec §5).
- Room: never destructive. The upgrade from DB v5 (tag `v1.2.3`) to v6 must keep every row.
- Nothing in `cacheDir` for download data. Work files go in `getExternalFilesDir(null)/downloads/<id>/`.
- No empty `catch` in engine code. Every caught exception is either classified into `ErrorKind` or rethrown, and `CancellationException` is always rethrown.
- Progress goes to `StateFlow` at most ~4 times per second, and to Room at most every 2 s plus on every status change. No `runBlocking` anywhere in the engine.
- Default format: `-f "bv*+ba/b" -S "vcodec:h264,res,acodec:m4a" --merge-output-format mp4` (spec §6.11).
- Device test target: Pixel 7 Pro, Android 17, via `~/Android/Sdk/platform-tools/adb`.
- Legal: no pirate sources, hosters or catalogues anywhere.
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. **Pause pressed during the audio stream of a merged download, then resume.** Expected: progress continues from about the same value, the final file has both audio and video, and the progress never shows 0 % or a frozen bar. Pinned in Task 4 (`resumeDuringSecondStreamKeepsProgress`) and Task 8 (`pauseThenResumeReusesWorkDir`).
2. **Two downloads with the same title, started at the same time.** Expected: two distinct files and no cross-contamination. Pinned in Task 5 (`sameTitleProducesDistinctFinalNames`) and Task 8 (`concurrentEnqueueNeverRunsSameIdTwice`).
3. **Process killed during FINALIZING (copy half done).** Expected: on restart the copy is redone from the work file and the row ends COMPLETED with the right size. Pinned in Task 9 (`finalizingWithPartialCopyIsRedone`).
4. **A yt-dlp error message nobody anticipated.** Expected: kind UNKNOWN, 2 retries, then FAILED with the raw text visible in "Détails". Never a silent stop. Pinned in Task 3 (`unknownMessageIsUnknownKind`) and Task 8 (`unknownErrorRetriesTwiceThenFails`).
5. **Tap on a COMPLETED item whose file was deleted outside the app.** Expected: a dialog offering stream or re-download, never automatic streaming. Pinned in Task 12 (manual step 6) and Task 9 (`completedWithMissingFileIsFlagged`).

---

## File Map

New package `com.raouf.grabit.engine` (all paths below are under `app/src/main/java/com/raouf/grabit/`):

| File | Responsibility |
|---|---|
| `engine/model/EngineTypes.kt` | `WaitReason`, `ErrorKind`, `RetryDecision`, `NewDownload`, `LiveProgress`, `DrainResult` |
| `engine/ErrorClassifier.kt` | raw yt-dlp/system text → `ErrorKind`; `ErrorPolicy.decide()` |
| `engine/ProgressTracker.kt` | parses progress-template lines, computes the weighted global progress |
| `engine/FileNaming.kt` | final display name, uniqueness, target subfolder (fixes the double `Grabit`) |
| `engine/YtDlpArgs.kt` | builds the yt-dlp argument list for a download |
| `engine/YtDlpRunner.kt` | interface + `YoutubeDlRunner` impl wrapping `YoutubeDL.getInstance()` |
| `engine/EngineGate.kt` | shared/exclusive lock between downloads and yt-dlp updates; update logic |
| `engine/Finalizer.kt` | copies the work file to SAF/MediaStore, verifies size |
| `engine/Reconciler.kt` | startup repair of rows and orphan work dirs |
| `engine/DownloadEngine.kt` | state machine, queue, concurrency, pause/resume/cancel/retry, `drain()` |
| `engine/DownloadLogStore.kt` | last 200 log lines per download in `filesDir/logs/<id>.log` |
| `engine/host/DownloadScheduler.kt` | `kick()`: picks the job (34+) or the service (<34) |
| `engine/host/DownloadJobService.kt` | API 34+ user-initiated job host |
| `engine/host/DownloadForegroundService.kt` | API 26–33 host (replaces `service/DownloadService.kt`) |
| `engine/host/EngineNotifications.kt` | channels, group/per-item/finished/error notifications |
| `engine/host/BootReceiver.kt` | API <34 restart after boot |

Removed at the end (Task 13): `data/downloader/GrabitDownloadManager.kt`, `service/DownloadService.kt`, the `ErrorParser` object (replaced by `ErrorClassifier` plus messages).

Tests live under `app/src/test/java/com/raouf/grabit/engine/` (JVM/Robolectric). The Room migration test is under `app/src/androidTest/java/com/raouf/grabit/data/db/`.

---

### Task 0: Toolchain, test infra, housekeeping

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `.gitignore`, `.github/workflows/release.yml`
- Delete (git rm): `hs_err_pid47380.log`, `replay_pid47380.log`
- Mode: `gradlew` → executable
- Create: `app/src/test/java/com/raouf/grabit/SmokeTest.kt`

**Interfaces:** Produces the test command used by every later task:
`bash gradlew :app:testDebugUnitTest --tests '<FQN>'` (with the JAVA_HOME from Global Constraints).

- [ ] **Step 1:** Add the catalog entries `junit = "4.13.2"`, `coroutines-test = "1.9.0"` (`org.jetbrains.kotlinx:kotlinx-coroutines-test`), `robolectric = "4.14.1"`, `androidx-test-core = "1.6.1"`, `room-testing` (same `room` version), `androidx-test-runner = "1.6.2"` and `androidx-test-ext-junit = "1.2.1"`. Wire them in `app/build.gradle.kts`:
  - `testImplementation`: junit, coroutines-test, robolectric, test-core, room-testing.
  - `androidTestImplementation`: test-runner, ext-junit, room-testing.
  - `testOptions { unitTests.isIncludeAndroidResources = true }`.
  - `defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"`.
  - KSP arg `room.schemaLocation = "$projectDir/schemas"` and `sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")`.
- [ ] **Step 2:** Write `SmokeTest.smokeRuns()` asserting `1 + 1 == 2`. Run `bash gradlew :app:testDebugUnitTest --tests 'com.raouf.grabit.SmokeTest'`. Expected: PASS.
- [ ] **Step 3:** In `app/build.gradle.kts:39-41`, replace the fallback password with nothing. If `GRABIT_KS_PASS` or `GRABIT_KEY_PASS` is missing, do not set `signingConfig` for release, so the release build is unsigned rather than signed with a public password. Add `hs_err_pid*`, `replay_pid*`, `*.log` and `/app/schemas/` to `.gitignore`. **Do not ignore the schemas:** they must be committed, so drop that last entry if you add it by mistake. `git rm` the two log files. Run `git update-index --chmod=+x gradlew`. In `release.yml`, set `fetch-depth: 0` on the checkout step.
- [ ] **Step 4:** Run `bash gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit: `chore: test infra, remove keystore password fallback, untrack crash logs, full-depth CI checkout`.

The keystore password itself must be rotated by the owner. Note this in the PR description; do not attempt it.

### Task 1: Data model + Room migration 5→6

**Files:**
- Create: `engine/model/EngineTypes.kt`
- Modify: `domain/model/DownloadStatus.kt`, `domain/model/Download.kt`, `data/db/DownloadEntity.kt`, `data/db/AppDatabase.kt`, `data/db/DownloadDao.kt`, `di/AppModule.kt`
- Create: `data/db/Migrations.kt`
- Test: `app/src/androidTest/java/com/raouf/grabit/data/db/MigrationTest.kt`, `app/src/test/java/com/raouf/grabit/data/db/DownloadEntityTest.kt`

**Interfaces (Produces):**
```kotlin
enum class DownloadStatus { QUEUED, EXTRACTING, DOWNLOADING, POST_PROCESSING, FINALIZING, COMPLETED, PAUSED, WAITING, FAILED }
enum class WaitReason { NETWORK, WIFI, STORAGE }
enum class ErrorKind { NETWORK, EXPIRED, BOT_CHECK, LOGIN_REQUIRED, GEO, UNSUPPORTED, FORMAT_UNAVAILABLE, STORAGE, ENGINE, UNKNOWN }
sealed interface RetryDecision {
    data class RetryAfter(val delayMs: Long, val fallbackFormat: String? = null) : RetryDecision
    data object RetryAfterEngineUpdate : RetryDecision
    data class WaitFor(val reason: WaitReason) : RetryDecision
    data object Fail : RetryDecision
}
data class NewDownload(val url: String, val title: String, val thumbnail: String?, val source: VideoSource,
    val formatId: String, val quality: String, val isAudioOnly: Boolean, val subLangs: String? = null,
    val playlistId: String? = null, val playlistTitle: String? = null,
    val cookiesPath: String? = null, val userAgent: String? = null)
data class LiveProgress(val id: Long, val fraction: Float, val downloadedBytes: Long, val totalBytes: Long?,
    val speedBytesPerSec: Long?, val etaSeconds: Long?)
enum class DrainResult { IDLE, WAITING_CONSTRAINT, STOPPED }
```
New `DownloadEntity` and `Download` columns, all nullable or defaulted:
- `waitReason: String?`
- `errorKind: String?`
- `attempt: Int = 0`
- `downloadedBytes: Long = 0`
- `totalBytes: Long?`
- `workDir: String?`
- `cookiesPath: String?`
- `userAgent: String?`
- `nextRetryAt: Long?`
- `fileMissing: Boolean = false`

`filePath` now holds **only** the final location, set at COMPLETED. It is never the temp path.

New DAO methods (all `suspend`):
- `setStatus(id, status, waitReason: String?, errorKind: String?, errorMessage: String?)`
- `setBytes(id, downloaded: Long, total: Long?, progress: Float)`
- `setWorkDir(id, dir: String)`
- `incrementAttempt(id)`
- `resetAttempt(id)`
- `setNextRetryAt(id, at: Long?)`
- `getByStatuses(statuses: List<String>): List<DownloadEntity>`
- `getAll(): List<DownloadEntity>`
- `setFileMissing(id, missing: Boolean)`
- `markCompleted(id, path, size, time)` (keep)

`observeActive()` must include every non-terminal status: QUEUED, EXTRACTING, DOWNLOADING, POST_PROCESSING, FINALIZING, PAUSED, WAITING.

- [ ] **Step 1: Failing test.** `DownloadEntityTest.unknownStatusMapsToFailed()` checks that `DownloadEntity(..., status = "WAITING_NETWORK").toDomain().status == DownloadStatus.FAILED`. Before the migration, that legacy value is not a valid enum. `legacyMappingIsHandledByMigration` is covered in Step 3.
- [ ] **Step 2:** Implement the types and columns. Set `AppDatabase.version = 6` and `exportSchema = true`. In `AppModule`, remove `.fallbackToDestructiveMigration()` and add `.addMigrations(MIGRATION_5_6)`.
- [ ] **Step 3: `MIGRATION_5_6` in `Migrations.kt`.**
  - Add each new column with `ALTER TABLE downloads ADD COLUMN …`. Use `NOT NULL DEFAULT 0` for `attempt`, `downloadedBytes` and `fileMissing`.
  - `UPDATE downloads SET status='WAITING', waitReason='NETWORK' WHERE status='WAITING_NETWORK'`.
  - `UPDATE downloads SET status='QUEUED' WHERE status IN ('DOWNLOADING','EXTRACTING')`.
  - `UPDATE downloads SET filePath=NULL WHERE status!='COMPLETED'`, because the old code stored `.part` temp paths there.

  Test `MigrationTest.migrate5To6KeepsRowsAndMapsLegacyStatuses` uses `MigrationTestHelper`. It creates a v5 DB by hand-executing the v5 `CREATE TABLE`, copied from the `DownloadEntity` at tag `v1.2.3` (`git show v1.2.3:app/src/main/java/com/raouf/grabit/data/db/DownloadEntity.kt`). It inserts one COMPLETED, one WAITING_NETWORK and one DOWNLOADING row with `filePath='/x.part'`, migrates, and asserts:
  - 3 rows remain;
  - the WAITING_NETWORK row is now `WAITING`/`NETWORK`;
  - the DOWNLOADING row is now `QUEUED` with `filePath` null;
  - the COMPLETED row keeps its path.
- [ ] **Step 4:** Run `bash gradlew :app:testDebugUnitTest --tests '*DownloadEntityTest'` (PASS). Then, with the phone connected, run `bash gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.raouf.grabit.data.db.MigrationTest`. Expected: PASS.
- [ ] **Step 5:** Fix the compile errors this causes in existing UI code. Map `WAITING_NETWORK` usages to `WAITING`. Old `DownloadService`/`GrabitDownloadManager` may keep compiling with minimal edits; they are deleted in Task 13. Run `bash gradlew assembleDebug`. Expected: SUCCESS.
- [ ] **Step 6:** Commit, including `app/schemas/`: `feat(db): v6 schema with wait/error kinds, byte progress, non-destructive migration`.

### Task 2: Download log store

**Files:** Create `engine/DownloadLogStore.kt`. Test: `engine/DownloadLogStoreTest.kt`.

**Interfaces (Produces):**
```kotlin
class DownloadLogStore @Inject constructor(@ApplicationContext ctx: Context) {
    fun append(id: Long, line: String)   // keeps the last 200 lines, in memory + flushed to filesDir/logs/<id>.log
    suspend fun flush(id: Long)
    fun read(id: Long): String           // what "Détails" shows
    fun delete(id: Long)
}
```
- [ ] **Step 1:** Robolectric tests:
  - `keepsOnlyLast200Lines`: append 250 lines, flush, then `read` has exactly 200 lines and the first is `line 50`.
  - `deleteRemovesFile`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Use an `ArrayDeque` per id. `flush` writes on `Dispatchers.IO`. Engine progress lines (`GRABIT|…`) are **not** logged; everything else is.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 3: Error classifier + retry policy

**Files:** Create `engine/ErrorClassifier.kt`. Test: `engine/ErrorClassifierTest.kt`.

**Interfaces (Produces):**
```kotlin
object ErrorClassifier { fun classify(raw: String?, cause: Throwable? = null): ErrorKind }
object ErrorPolicy { fun decide(kind: ErrorKind, attempt: Int): RetryDecision }  // attempt = failures so far (1 on first failure)
```
- [ ] **Step 1: Failing tests.** One assertion per row. Matching is case-insensitive substring.

| Input contains | Expected kind |
|---|---|
| `Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>` | NETWORK |
| `Read timed out` / `Connection reset by peer` / `Network is unreachable` | NETWORK |
| `HTTP Error 403: Forbidden` | EXPIRED |
| `Sign in to confirm you’re not a bot` (curly and straight apostrophe) | BOT_CHECK |
| `This video is private` / `Sign in to confirm your age` / `login required` / `cookies` | LOGIN_REQUIRED |
| `not available in your country` / `geo restricted` | GEO |
| `Unsupported URL` / `No suitable extractor` | UNSUPPORTED |
| `Requested format is not available` | FORMAT_UNAVAILABLE |
| `No space left on device` / `[Errno 28]` | STORAGE |
| `yt-dlp failed to initialize` / `ffmpeg not found` / `python` + `Traceback` + `ImportError` | ENGINE |
| `something weird` | UNKNOWN (`unknownMessageIsUnknownKind`) |

The `cause` parameter: `java.net.UnknownHostException` gives NETWORK, and `java.io.IOException` with `ENOSPC` gives STORAGE.

`ErrorPolicy.decide` table (`attempt` = 1, 2, 3…):

| Kind | attempt | Decision |
|---|---|---|
| NETWORK | any | `WaitFor(NETWORK)` |
| EXPIRED | 1, 2, 3 | `RetryAfter(5_000)`, `RetryAfter(30_000)`, `RetryAfter(120_000)` |
| EXPIRED | ≥4 | `Fail` |
| BOT_CHECK, UNSUPPORTED, ENGINE | 1 | `RetryAfterEngineUpdate` |
| BOT_CHECK, UNSUPPORTED, ENGINE | ≥2 | `Fail` |
| LOGIN_REQUIRED, GEO | any | `Fail` |
| FORMAT_UNAVAILABLE | 1 | `RetryAfter(0, fallbackFormat = "bv*+ba/b")` |
| FORMAT_UNAVAILABLE | ≥2 | `Fail` |
| STORAGE | any | `WaitFor(STORAGE)` |
| UNKNOWN | 1, 2 | `RetryAfter(5_000)`, `RetryAfter(30_000)` |
| UNKNOWN | ≥3 | `Fail` |

- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Check STORAGE and NETWORK before the others, because yt-dlp wraps them in generic text.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 4: Progress tracker

**Files:** Create `engine/ProgressTracker.kt`. Test: `engine/ProgressTrackerTest.kt`.

**Interfaces (Produces):**
```kotlin
const val PROGRESS_PREFIX = "GRABIT|"
// yt-dlp is given: --progress-template "download:GRABIT|%(info.format_id)s|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s"
class ProgressTracker(private val streamSizes: Map<String, Long?>, initialDownloaded: Long = 0) {
    fun onLine(line: String): Boolean          // true if it was a progress line and state changed
    val fraction: Float                        // 0..1, never decreases
    val downloadedBytes: Long
    val totalBytes: Long?
    val speed: Long?
    val eta: Long?
}
```
`streamSizes` maps format_id to its size (`filesize ?: filesize_approx`) for each requested format. It is taken from the info JSON (`requested_formats[]`, or the top-level format for single-stream downloads). An empty map means unknown.

Values that yt-dlp prints as `NA` or `None` parse as null.

- [ ] **Step 1: Failing tests.**
  - `singleStreamFraction`: sizes `{"18":1000}`, line `GRABIT|18|250|1000|NA|100.0|7`, gives fraction 0.25 and speed 100.
  - `twoStreamsWeightedBySize`: sizes `{"137":900,"140":100}`. After `137` reaches 900/900 the fraction is 0.9. After `140` reaches 50/100 it is 0.95.
  - `resumeDuringSecondStreamKeepsProgress`: same sizes, a new tracker (as after a resume). First line `GRABIT|140|60|100|…` gives a fraction ≥ 0.9. The 137 stream is assumed complete because the first line is for a later stream in requested order, so the requested order must be kept: use a `LinkedHashMap`.
  - `unknownSizesFallBackToEqualWeights`: `{"a":null,"b":null}`. `a` at 50/100 (total from the line) gives 0.25.
  - `neverDecreasesNorExceedsOne`: the fraction never decreases and never goes above 1.
  - `nonProgressLineIgnored`: `[download] Destination: x` returns false.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Weighted sum over streams in order, where earlier streams count as complete once a later stream reports. Clamp to [0, 1] and keep a monotonic max.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 5: File naming

**Files:** Create `engine/FileNaming.kt`. Test: `engine/FileNamingTest.kt`.

**Interfaces (Produces):**
```kotlin
object FileNaming {
    fun sanitize(title: String): String                                         // strips \ / : * ? " < > |, control chars, trims dots/spaces, max 120 chars, "video" if empty
    fun uniqueName(base: String, ext: String, exists: (String) -> Boolean): String  // "T.mp4", then "T (2).mp4", "T (3).mp4"…
    fun subfolderPath(pickedTreeName: String?, source: VideoSource, isAudioOnly: Boolean, autoSubfolder: Boolean): List<String>
}
```
`subfolderPath` returns the folders to create under the picked root:
- If the picked root's name equals `Grabit` (case-insensitive), do **not** add another `Grabit` (spec §6.5).
- Otherwise start with `["Grabit"]`.
- Then append `Audio` or `source.folder` when `autoSubfolder` is on.

- [ ] **Step 1: Failing tests.**
  - `sanitizeStripsForbidden`: `a/b:c*?"<>|` becomes `a_b_c______`.
  - `sanitizeEmptyFallsBack`.
  - `sanitizeTruncates120`.
  - `sameTitleProducesDistinctFinalNames`: with `exists = { it == "T.mp4" }` the result is `T (2).mp4`.
  - `pickedGrabitNotDoubled`: `subfolderPath("Grabit", YOUTUBE, false, true) == listOf("YouTube")`.
  - `otherRootGetsGrabit`: `subfolderPath("Download", YOUTUBE, false, true) == listOf("Grabit","YouTube")`.
  - `audioFolder`.
  - `noAutoSub`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 6: yt-dlp args + runner abstraction

**Files:** Create `engine/YtDlpArgs.kt`, `engine/YtDlpRunner.kt`. Test: `engine/YtDlpArgsTest.kt`.

**Interfaces (Produces):**
```kotlin
object Formats { const val COMPAT_DEFAULT = "bv*+ba/b"; const val COMPAT_SORT = "vcodec:h264,res,acodec:m4a" }
const val FINAL_PATH_PREFIX = "GRABIT_FILE|"
data class ArgsInput(val url: String, val workDir: File, val id: Long, val formatId: String, val isAudioOnly: Boolean,
    val subLangs: String?, val cookiesPath: String?, val userAgent: String?, val compatSort: Boolean, val jsRuntimeArg: String?)
object YtDlpArgs { fun download(input: ArgsInput): List<String>; fun infoJson(url: String, cookiesPath: String?, userAgent: String?, jsRuntimeArg: String?): List<String> }

interface YtDlpRunner {
    /** Runs yt-dlp; onLine gets every stdout line. Throws on non-zero exit with stderr in the message. */
    suspend fun run(processId: String, args: List<String>, onLine: (String) -> Unit): String  // returns full stdout
    fun kill(processId: String): Boolean
}
class YoutubeDlRunner @Inject constructor() : YtDlpRunner  // wraps YoutubeDL.getInstance().execute(request, processId, callback)
```
`YtDlpArgs.download` must contain, as tested:
- `-o <workDir>/<id>.%(ext)s`
- `--no-playlist`, `--continue`, `--no-mtime`, `--newline`, `--progress`
- `--socket-timeout 20`, `--retries 10`, `--fragment-retries 10`
- `--progress-template` with the exact template from Task 4
- `--print after_move:GRABIT_FILE|%(filepath)s`
- **Not** `--no-check-certificates`. Removing it is a deliberate security fix; the old code passed it.
- Video:
  - `-f <formatId>` and `--merge-output-format mp4`;
  - when `formatId == Formats.COMPAT_DEFAULT && compatSort`, also `-S vcodec:h264,res,acodec:m4a`.
- Audio: `-x --audio-format mp3` and `-f ba/b`.
- Subtitles: `--write-subs --embed-subs --sub-langs <l> --convert-subs srt`.
- Cookies: `--cookies <path>`. User agent: `--user-agent <ua>`.
- When set, `jsRuntimeArg` is appended as its own option pair. Its exact form is decided in Task 11.

`--print` implies `--quiet`, which is why `--progress` is mandatory.

- [ ] **Step 1: Failing tests.** `videoDefaultHasCompatSort`, `explicitFormatHasNoSort`, `audioArgs`, `subsArgs`, `cookiesAndUa`, `outputTemplateUsesIdNotTitle`, `noCheckCertificatesAbsent`, `printsFinalPathAndForcesProgress`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement `YtDlpArgs`. Implement `YoutubeDlRunner`:
  - build a `YoutubeDLRequest(url)` and `addOption` each pair;
  - the callback forwards `line` to `onLine`;
  - map `YoutubeDLException`/`InterruptedException` to an `IOException` carrying stderr;
  - `kill` calls `destroyProcessById`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 7: Engine gate + yt-dlp updates

**Files:**
- Create: `engine/EngineGate.kt`
- Modify: `GrabitApp.kt` (remove the update on every start; init becomes `EngineGate.init()`), `data/updater/YtDlpUpdateWorker.kt` (call `gate.update()`), `data/prefs/UserPreferences.kt` (add `ytdlpChannel: Flow<String>` with `"stable"`/`"nightly"`, `lastEngineUpdate: Flow<Long>`)
- Test: `engine/EngineGateTest.kt`

**Interfaces (Produces):**
```kotlin
enum class UpdateOutcome { UPDATED, ALREADY_UP_TO_DATE, FAILED, SKIPPED_RECENT }
@Singleton class EngineGate @Inject constructor(..., private val updater: EngineUpdater) {
    val ready: StateFlow<Boolean?>                 // null = initializing, false = init failed (UI shows banner)
    val version: StateFlow<String?>
    suspend fun init()                             // YoutubeDL + FFmpeg init once; never updates
    suspend fun <T> useEngine(block: suspend () -> T): T   // shared; suspends while an update holds exclusive
    suspend fun update(force: Boolean = false): UpdateOutcome  // waits until no useEngine is active, blocks new ones meanwhile; SKIPPED_RECENT if !force and last update < 6 h
}
interface EngineUpdater { suspend fun update(channel: String): UpdateOutcome; fun version(): String? }  // real impl wraps YoutubeDL.updateYoutubeDL(ctx, UpdateChannel)
```
- [ ] **Step 1: Failing tests,** with a fake `EngineUpdater` that suspends on a `CompletableDeferred`.
  - `updateWaitsForActiveDownloads`: a `useEngine` block is running, `update()` does not call the updater until the block ends.
  - `newDownloadsWaitDuringUpdate`: while the fake update is suspended, a new `useEngine` does not enter.
  - `recentUpdateSkipped`: the last update was 1 h ago, so `update()` returns `SKIPPED_RECENT` and `update(force=true)` returns `UPDATED`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement with a `Mutex` plus an active counter and a `MutableStateFlow<Boolean>` "updating" flag (readers suspend with `first { !it }`). Init failures set `ready = false` and log to Crashlytics as non-fatal (`FirebaseCrashlytics.getInstance().recordException`).
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 8: DownloadEngine (state machine)

**Files:** Create `engine/DownloadEngine.kt`. Test: `engine/DownloadEngineTest.kt` (Robolectric + in-memory Room + fake `YtDlpRunner` + fake `Finalizer` + `StandardTestDispatcher`).

**Interfaces:**
- Consumes: Tasks 1–7, plus `Finalizer` (Task 9) through this interface, which this task defines:
  ```kotlin
  interface FileFinalizer { suspend fun finalize(id: Long, workFile: File, title: String, source: VideoSource, isAudioOnly: Boolean, onProgress: (Float) -> Unit): FinalizeResult }
  sealed interface FinalizeResult { data class Ok(val location: String, val size: Long) : FinalizeResult; data class Failed(val kind: ErrorKind, val message: String) : FinalizeResult }
  ```
- Produces:
  ```kotlin
  @Singleton class DownloadEngine @Inject constructor(dao, runner: YtDlpRunner, gate: EngineGate, finalizer: FileFinalizer,
        logs: DownloadLogStore, prefs: UserPreferences, connectivity: ConnectivityChecker, clock: () -> Long, freeBytes: () -> Long, @ApplicationContext ctx) {
      val progress: StateFlow<Map<Long, LiveProgress>>
      fun progressOf(id: Long): Flow<LiveProgress?>
      suspend fun enqueue(req: NewDownload): Long          // inserts QUEUED (or EXTRACTING when title unknown), returns id; caller then calls scheduler.kick()
      suspend fun pause(id: Long)
      suspend fun resume(id: Long)                         // PAUSED/WAITING/FAILED → QUEUED, keeps bytes
      suspend fun retry(id: Long)                          // FAILED → QUEUED, resets attempt, keeps bytes
      suspend fun cancel(id: Long)                         // kill, delete workDir + log, delete row
      suspend fun retryFinalize(id: Long)
      suspend fun drain(): DrainResult                     // runs until nothing QUEUED/active; WAITING_CONSTRAINT if only WAITING rows remain
      suspend fun stopAllForSystem()                       // host is being stopped: kill processes, active rows → QUEUED (not PAUSED)
  }
  interface ConnectivityChecker { fun isOnline(): Boolean; fun isUnmetered(): Boolean }
  ```

Behaviour that the tests pin:
- **One `Mutex`** guards every status write and the `running: MutableMap<Long, Job>`. `drain()` launches up to `prefs.maxConcurrent` (new pref, 1..5, default 3) child jobs inside a `supervisorScope`. It loops: pick the oldest QUEUED rows whose `nextRetryAt` is null or ≤ now, and launch them. It wakes when a child finishes or at the earliest `nextRetryAt`.
- **Per-download lifecycle:**
  1. Check Wi-Fi only (`prefs.wifiOnly` && `!isUnmetered()`), which gives `WAITING/WIFI`. If `!isOnline()`, `WAITING/NETWORK`.
  2. `EXTRACTING`: `runner.run(infoJson)` inside `gate.useEngine`, parse `requested_formats` sizes for `ProgressTracker`, fill title/thumbnail if they are placeholders.
  3. `setWorkDir`.
  4. `DOWNLOADING`: `runner.run(download args)`, lines go to the tracker and the logs. Throttle the flows: emit `progress` when ≥250 ms have passed, and write Room with `setBytes` when ≥2 s have passed.
  5. When a line contains `[Merger]`, `[ExtractAudio]` or `[EmbedSubtitle]`, go to `POST_PROCESSING`.
  6. A `GRABIT_FILE|` line gives the work file.
  7. `FINALIZING`: `finalizer.finalize`.
  8. `markCompleted`, then delete the work dir.
- **Pause/cancel ordering:** inside the mutex, write PAUSED (or delete for cancel) **first**, record the id in `userStopped`, then `runner.kill`. When the child sees the exception and the id is in `userStopped`, it exits without classifying.
- **Errors:** `kind = ErrorClassifier.classify(msg, e)`, `incrementAttempt`, then apply `ErrorPolicy.decide(kind, attempt)`:
  - `RetryAfter`: QUEUED with `nextRetryAt = now + delay` (and the fallback format if one is given);
  - `RetryAfterEngineUpdate`: `gate.update(force=false)`, then QUEUED;
  - `WaitFor`: `WAITING` plus the reason;
  - `Fail`: `FAILED`, `errorKind` and the classified message. The raw text stays in the logs.
- `FinalizeResult.Failed` → `FAILED` with kind STORAGE. **The work dir is kept.**

- [ ] **Step 1: Failing tests** (fake runner scripted per call).
  - `happyPathReachesCompletedThroughAllStates`: record the status sequence; it equals `[QUEUED, EXTRACTING, DOWNLOADING, POST_PROCESSING, FINALIZING, COMPLETED]` and `filePath` is the finalizer's location.
  - `concurrentEnqueueNeverRunsSameIdTwice`: two `drain()` calls in parallel with 5 queued rows; the fake runner counts concurrent runs per id, max 1, and total concurrent ≤ 3.
  - `pauseWritesPausedBeforeKill`: the fake runner's `kill` asserts the DB already says PAUSED; the final status is PAUSED and the attempt count is unchanged.
  - `pauseThenResumeReusesWorkDir`: same `workDir`, and the second download args contain `--continue` and the same `-o`.
  - `networkErrorGoesWaitingNetwork`, which also checks that `drain()` returns `WAITING_CONSTRAINT`.
  - `expiredRetriesWithBackoff`: `nextRetryAt` is now+5000, then now+30000, using a fake clock.
  - `unknownErrorRetriesTwiceThenFails`: the end state is `FAILED`, kind `UNKNOWN`, and `logs.read(id)` contains the raw message.
  - `formatUnavailableFallsBackOnce`: the second run's args contain `-f bv*+ba/b`.
  - `finalizeFailureKeepsWorkFile`: `FAILED`/`STORAGE`, and the work file still exists.
  - `cancelDeletesRowAndWorkDir`.
  - `stopAllForSystemRequeues`: active rows become `QUEUED`, not PAUSED.
  - `wifiOnlyOnMeteredWaitsWifi`.
  - `insufficientSpaceWaitsStorage`: info JSON total 5 GB, fake free space 1 GB (inject `freeBytes: () -> Long`), gives `WAITING`/`STORAGE` without running the download.
  - `progressNeverWrittenMoreThanEvery2s`: 100 progress lines within 1 s of fake time give ≤ 1 `setBytes` call; use a spy DAO wrapper or count via a test hook.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement per the behaviour above.
- [ ] **Step 4:** Run. Expected: all PASS.
- [ ] **Step 5:** Commit.

### Task 9: Finalizer + Reconciler

**Files:** Create `engine/Finalizer.kt` (`class Finalizer : FileFinalizer`) and `engine/Reconciler.kt`. Tests: `engine/FinalizerTest.kt` (Robolectric, file-based fallback path), `engine/ReconcilerTest.kt`.

**Interfaces (Produces):**
```kotlin
class Reconciler @Inject constructor(dao, finalizer: FileFinalizer, @ApplicationContext ctx, logs: DownloadLogStore,
    fileAccess: FileAccess) { suspend fun reconcile(): Int /* rows changed */ }
interface FileAccess { fun exists(location: String): Boolean; fun size(location: String): Long? }  // handles content:// and absolute paths
```
**Finalizer:**
- SAF if `prefs.downloadDirUri` is writable. Use `FileNaming.subfolderPath(rootDoc.name, …)` and `FileNaming.uniqueName`.
- Otherwise MediaStore `Download/<subfolders>` on API ≥29, or the public Downloads folder on API <29.
- Copy with a 1 MiB buffer and report progress.
- **Verify** that the destination size equals the source size. If they differ, delete the partial destination and return `Failed(STORAGE, …)`.
- Delete the work file only after verification.
- MIME type from the extension: mp4 → `video/mp4`, mp3 → `audio/mpeg`, m4a → `audio/mp4`, webm → `video/webm`, mkv → `video/x-matroska`.

**Reconciler**, per spec §6.4:
- `EXTRACTING`, `DOWNLOADING` and `POST_PROCESSING` become `QUEUED`.
- `FINALIZING`:
  - if the work dir still has its file, re-run `finalize`;
  - if the work file is gone but the destination exists with the right size, mark `COMPLETED`;
  - otherwise go to `QUEUED`.
- `COMPLETED` with `!fileAccess.exists` gets `setFileMissing(true)`.
- Delete work dirs in `getExternalFilesDir/downloads/` whose id has no row, and delete orphan logs.

- [ ] **Step 1: Failing tests.**
  - `copiesAndVerifiesThenDeletesWork`
  - `sizeMismatchFailsAndKeepsWork`
  - `uniqueNameOnCollision`
  - `downloadingRowsRequeued`
  - `finalizingWithPartialCopyIsRedone`
  - `completedWithMissingFileIsFlagged`
  - `orphanWorkDirDeleted`
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 10: Hosts, scheduler, notifications

**Files:**
- Create: `engine/host/DownloadScheduler.kt`, `engine/host/DownloadJobService.kt`, `engine/host/DownloadForegroundService.kt`, `engine/host/EngineNotifications.kt`, `engine/host/BootReceiver.kt`, `engine/AndroidConnectivityChecker.kt`
- Modify: `AndroidManifest.xml`, `di/AppModule.kt` (bind `YtDlpRunner`, `FileFinalizer`, `ConnectivityChecker`, `EngineUpdater`, `FileAccess`, clock), `GrabitApp.kt` (on start: `gate.init()`, then `reconciler.reconcile()`, then `scheduler.kick()` only if the app is in the foreground)

**Interfaces (Produces):**
```kotlin
@Singleton class DownloadScheduler @Inject constructor(@ApplicationContext ctx, dao) {
    suspend fun kick()   // API 34+: schedule UIDT job id 4242 if not already pending/running; API <34: startForegroundService(DownloadForegroundService)
}
```
**API 34+ job:**
- `JobInfo.Builder(4242, …)` with `.setUserInitiated(true)`, `.setPersisted(true)` and `.setRequiredNetworkType(if (wifiOnly) NETWORK_TYPE_UNMETERED else NETWORK_TYPE_ANY)`.
- `.setEstimatedNetworkBytes(sum of known totalBytes or JobInfo.NETWORK_BYTES_UNKNOWN, 0)`.
- `kick()` only from a foreground context (enqueue/resume/retry come from UI actions). If `schedule` throws `IllegalStateException` / returns `RESULT_FAILURE` because we're in the background, post the "Touchez pour reprendre" notification; its PendingIntent opens `MainActivity` with `EXTRA_KICK=true`.
- `onStartJob`: `setNotification(params, NOTIF_ID, …, JOB_END_NOTIFICATION_POLICY_DETACH)`, then launch `engine.drain()`.
- When drain returns `IDLE`, call `jobFinished(params, false)`. When it returns `WAITING_CONSTRAINT`, call `jobFinished(params, true)`.
- `onStopJob`: `engine.stopAllForSystem()` and return `true`.

**API <34 service:**
- `foregroundServiceType="dataSync"`, `START_STICKY`.
- It loops `drain()`. On `WAITING_CONSTRAINT` it stays alive with the notification "En attente du réseau…" and waits on its own `NetworkCallback`, then drains again.
- It stops only on `IDLE`.
- `onTimeout(startId, fgsType)` (API 35 path is not hit here but implement it anyway) calls `stopAllForSystem()` and `stopSelf()`.

**Notifications:**
- One group summary plus one child per active id: title, percentage, speed, and actions Pause / Annuler (PendingIntents to a small `EngineActionReceiver` calling the engine).
- A completion notification "N téléchargements terminés" with Open.
- An error notification with Réessayer.
- Text in English for now. The i18n plan moves it to resources.

**Manifest:**
- `RUN_USER_INITIATED_JOBS` and `RECEIVE_BOOT_COMPLETED`.
- `DownloadJobService` with `android:permission="android.permission.BIND_JOB_SERVICE"`.
- `DownloadForegroundService` (`dataSync`).
- `BootReceiver`: API <34 only. Check `Build.VERSION.SDK_INT` in code, because on 34+ persisted jobs survive reboot. It calls `reconcile()` and then starts the FGS if rows are QUEUED/WAITING. Starting an FGS from `BOOT_COMPLETED` is allowed.
- `EngineActionReceiver`.
- Remove the old `.service.DownloadService` entry in Task 13.

- [ ] **Step 1: Failing test.** `DownloadSchedulerTest` (Robolectric, `@Config(sdk=[34])` and `[33]`):
  - on 34 `kick()` schedules a job with id 4242 and `isUserInitiated`;
  - on 33 it starts `DownloadForegroundService`;
  - a second `kick()` while the job is pending does not schedule twice.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement the hosts, notifications and manifest.
- [ ] **Step 4:** Run the tests (PASS), then `bash gradlew assembleDebug` (SUCCESS).
- [ ] **Step 5: Device check.** `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Start a long download, press Home, wait 2 min: the notification keeps progressing. Then `adb shell am kill com.raouf.grabit` and relaunch the app: the download resumes from its bytes.
- [ ] **Step 6:** Commit.

### Task 11: YouTube JS runtime (investigation + integration)

**Goal (spec §6.9):** YouTube downloads reliably, including ≥1080p, with up-to-date yt-dlp. yt-dlp ≥2025.11.12 needs an external JS runtime (Deno, Node, QuickJS or QuickJS-ng, Bun). youtubedl-android 0.18.1 ships none, as far as we know.

**Files:** to be decided by the investigation. Expect `app/src/main/jniLibs/<abi>/lib<runtime>.so` (an executable packaged as a native lib, so it is extractable and executable from `nativeLibraryDir`), `engine/JsRuntime.kt` providing `fun jsRuntimeArg(): String?` consumed by `ArgsInput.jsRuntimeArg`, and `app/build.gradle.kts` (`packaging.jniLibs.useLegacyPackaging = true`, ABI splits).

- [ ] **Step 1: Reproduce.** On the Pixel, run a debug build with a temporary debug-only button or `adb shell run-as com.raouf.grabit` script that executes yt-dlp `-F <youtube url>` through the runner after `gate.update(force=true)`. Save the output to the log. Record whether it warns about a missing JS runtime and which formats are listed.
- [ ] **Step 2: Choose a runtime.** Prefer QuickJS-ng: small static binary, available for aarch64/armv7/x86_64 Android. Use Deno only if QuickJS fails yt-dlp's EJS checks. Check yt-dlp's current wiki ("EJS") for the exact option. In recent versions it is `--js-runtimes quickjs:<path>`; verify against the installed yt-dlp version's `--help`.
- [ ] **Step 3: Integrate.**
  - Ship the binary per ABI.
  - `JsRuntime.jsRuntimeArg()` returns the option value pointing at `ctx.applicationInfo.nativeLibraryDir/lib<name>.so`, or null if it is absent.
  - Enable ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86_64`) plus a universal APK, and update `release.yml` to upload all four.
  - Update `data/updater/AppUpdateChecker.kt` to pick the asset matching `Build.SUPPORTED_ABIS[0]`, with the universal APK as fallback.
- [ ] **Step 4: Verify on device.** `-F` on 3 YouTube videos lists ≥1080p formats without the runtime warning. A full 1080p download completes, and `ffprobe` (or the player) shows H.264+AAC. The arm64 APK is < 120 MB.
- [ ] **Step 5:** Append a short "§6.9 résultat" note to the spec with the chosen runtime and option. Commit.

### Task 12: UI wiring + player contract

**Files:**
- Modify: `ui/home/HomeViewModel.kt`, `ui/preview/PreviewViewModel.kt`, `ui/playlist/PlaylistViewModel.kt`, `ui/playlist/PlaylistDetailViewModel.kt`, `ShareReceiverActivity.kt`, `MainActivity.kt` (deep link + `EXTRA_KICK`), `ui/components/DownloadCard.kt`, `ui/home/HomeScreen.kt`, `ui/navigation/NavGraph.kt:117-128,175-186`, `ui/player/PlayerActivity.kt:210-236`, `ui/settings/SettingsScreen.kt` + `SettingsViewModel.kt`
- Create: `ui/components/DownloadDetailsSheet.kt`, `engine/CodecSupport.kt`

**Interfaces:**
- Consumes: `DownloadEngine.enqueue/pause/resume/retry/cancel/retryFinalize/progressOf`, `DownloadScheduler.kick`, `DownloadLogStore.read`, `EngineGate.ready/version/update`.
- Produces: `object CodecSupport { fun canDecode(mime: String, width: Int, height: Int): Boolean }` (MediaCodecList, `REGULAR_CODECS`).

- [ ] **Step 1: Replace every `DownloadService.startDownload/pauseDownload/quickDownload` call** (listed by `grep -rn "DownloadService\." app/src/main`) with `engine.enqueue(...)` followed by `scheduler.kick()` (or `pause/resume/retry`).
  - Quick mode no longer extracts in the ViewModel. It enqueues `NewDownload(title = url, formatId = Formats.COMPAT_DEFAULT, quality = "Best", …)`, and the engine's EXTRACTING step fills in the title.
- [ ] **Step 2: `DownloadCard`.**
  - It collects `engine.progressOf(download.id)` itself, and `HomeScreen.kt:97` stops collecting `progressMap` at the root.
  - Labels per status: En file / Analyse… / Téléchargement % · vitesse · temps restant / Finalisation… / En pause / En attente du réseau / du Wi-Fi / d'espace / Échec (raison) / Terminé. Write them in English now; the i18n plan translates them.
  - Actions: Pause, Reprendre, Réessayer, Réessayer la finalisation (FAILED + STORAGE), Détails (opens `DownloadDetailsSheet` with the log and a Copy button), and Regarder pendant le téléchargement (explicit, only while DOWNLOADING).
  - `fileMissing` shows "Fichier introuvable" with Re-télécharger.
  - `LazyColumn` items use `key = { it.id }`, and the filter/search lists are wrapped in `remember(list, query, tab)`.
- [ ] **Step 3: NavGraph.** COMPLETED opens the player in local mode. `DOWNLOADING` opens streaming **only** through the explicit card action. FAILED and every other status never stream on tap; tapping a FAILED card opens Détails.
- [ ] **Step 4: PlayerActivity.**
  - Delete the silent CDN fallback (`:214-236`).
  - On a local `onPlayerError`, or if `FileAccess.exists` is false before preparing, show a dialog with the error reason and two buttons: "Streamer depuis la source" and "Re-télécharger" (re-download calls `engine.enqueue` with the same params, then `kick`).
  - Use `ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))`.
- [ ] **Step 5: Settings.**
  - "Téléchargements simultanés" slider (1–5).
  - "Qualité maximale (VP9/AV1)" toggle, mapped to `compatSort = false`.
  - About: yt-dlp version, last update date, "Mettre à jour le moteur" (`gate.update(force=true)` with a result snackbar), and "Canal nightly".
  - A banner on Home when `gate.ready == false`.
- [ ] **Step 6: Preview format picker.** For VP9/AV1 formats, call `CodecSupport.canDecode` and show a warning chip "Peut ne pas être lisible sur cet appareil" when it returns false.
- [ ] **Step 7:** Run `bash gradlew testDebugUnitTest assembleDebug`. Expected: all PASS and SUCCESS. Install on the device.
- [ ] **Step 8: Manual check, spec §7 items 1–8** (8 = language, which is deferred to the i18n plan; skip it here). Record the result of each item, pass or fail plus a note, in the PR description. Item 6 is Review Focus #5.
- [ ] **Step 9:** Commit.

### Task 13: Remove the old pipeline

**Files:**
- Delete: `service/DownloadService.kt`, `data/downloader/GrabitDownloadManager.kt`, `data/downloader/ErrorParser.kt`
- Modify: `AndroidManifest.xml` (remove the old service), `VideoExtractor.kt` (route through `gate.useEngine` and `YtDlpRunner`, drop `--no-check-certificates`, use `jsRuntimeArg`)

- [ ] **Step 1:** Delete the files and fix references. `grep -rn "GrabitDownloadManager\|DownloadService\b\|ErrorParser\|grabit_tmp\|runBlocking" app/src/main` returns nothing in engine/download code.
- [ ] **Step 2:** Run `bash gradlew testDebugUnitTest assembleRelease` with the env signing vars unset, which gives an unsigned release. Expected: SUCCESS. Install the debug build and redo spec §7 items 2 and 4 quickly.
- [ ] **Step 3:** Commit: `refactor: remove legacy download service and manager`.

---

## Self-review notes

- Spec coverage:

| Spec section | Covered by |
|---|---|
| §6.1 | Task 10 |
| §6.2, §6.3, §6.7 | Task 8 |
| §6.4 | Task 9 |
| §6.5 | Tasks 5 and 9 (free-space pre-check: Task 8 `insufficientSpaceWaitsStorage`) |
| §6.6 | Task 4 + throttling in Task 8 |
| §6.8 | Tasks 2, 3, 8 |
| §6.9 | Tasks 7 and 11 |
| §6.10 | Task 6 (args) and Task 1 (columns) |
| §6.11 | Tasks 6 and 12 |
| §6.12 | Task 12 |
| §6.13 | Task 10 |
| §6.14 | i18n plan |
| §6.15 | Task 0 (backup exclusion goes to the stabilization plan) |
| §6.16 | stabilization plan |
| §7 | Tasks 10 and 12 |

- Names used across tasks: `NewDownload`, `LiveProgress`, `DrainResult`, `ErrorKind`, `RetryDecision`, `FileFinalizer`/`FinalizeResult`, `ConnectivityChecker`, `FileAccess`, `Formats.COMPAT_DEFAULT`, `PROGRESS_PREFIX`, `FINAL_PATH_PREFIX`. Each is defined once, in Tasks 1, 4, 6 and 8–9.
