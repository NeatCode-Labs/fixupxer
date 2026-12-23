# Android Test Coverage for FixupXer

## v2.11.6 / 68 - Facebook /flx/warn unwrapping and native-app anti-loop guard - December 23, 2026

- Full debug and release unit suites passed with 1,018 tests each (zero failures, errors, or skips).
- Full cold Android 15 (API 35) instrumentation run passed 305/305 tests on `Pixel_API_35_Play` with zero failures, errors, or skips.
- Release lint completed with 50 warnings and zero errors. REUSE 3.3 compliance passed across 1,946/1,946 root files.
- Coverage spans offline Facebook `/flx/warn` redirect unwrapping (`facebook.com`, `www.facebook.com`, `m.facebook.com`, `web.facebook.com`) alongside `l.facebook.com/l.php` and `lm.facebook.com/l.php`, native-app routing exclusions for redirect/link-shim endpoints (`l.facebook.com`, `lm.facebook.com`, Facebook `/l.php` and `/flx/warn`, `l.instagram.com`, LinkedIn `/safety/go`, YouTube/`youtu.be` `/redirect`, including percent-encoded path forms), and Browser Mode `NativeBounceGuard` (referrer fast-path, caller-agnostic burst caps, TTL refresh on repeated bounces, and suppression across Priority, Remembered Route, and Ask-remember candidate flows without deleting saved routes).
- Syncs the MIT-licensed declarative rules catalog (`catalog/rules-catalog.json`) with offline deterministic Gradle codegen; zero Android permissions and 100% offline processing remain unchanged. No database schema migration was required.

### Signed release verification

- GitHub APK SHA-256 `4700ce6731b29fe2e9b8e3e0cb1e4f2ab9228b7b7c3c06f72d3e4d68eed4e18f` (built from fresh clone of mirror tag `v2.11.6` @ `ab5b30b7b0166954087baee949de264ceeec3f65`; no Play dependency metadata, ownership token, or baseline profile).
- Play AAB SHA-256 `09d21df019c45587c8a89efc18d3c6fdb1471b72f1f7b8585cb3a6dba6d7e79d` (built from root commit `7ffb78fb2d892537068ce3fc2a02b91bd9bebe45`).
- Play universal APK SHA-256 `8ba6a1cd12540d73f2566b012b3d3d5fea9e2fef00c34c7a69eb6d9ebc4c0c2f`.
- The root Play bundle and fresh-clone GitHub APK contain package `com.fixupxer`, version `2.11.6` (`68`), minSdk `21`, targetSdk `36`, and zero requested permissions. Release signing matched the project certificate (`78:E3:69:50:96:3A:98:EA:39:FE:30:B9:55:C2:73:64:E1:87:FE:CA:85:A1:AF:6A:D1:09:87:D1:5F:18:EC:2F`).
- The independent Linux F-Droid build used upstream `fdroiddata` revision `726ef566128cc4c14963429c84311873cf2c4132` and recipe SHA-256 `a216bb96ee16a4572686d1538f2bc4aaa98e091c22976ae9f9558154e37dd803` (unsigned APK SHA-256 `a569e77332a7966be8c39006690e1562975d6828b7403f940c5e934295120463`). `fdroidserver.common.verify_apks` passed, and after signature copying the APK matched the GitHub APK byte for byte (`4700ce6731b29fe2e9b8e3e0cb1e4f2ab9228b7b7c3c06f72d3e4d68eed4e18f`).
- The signed mirror APK and AAB-derived Play universal APK passed all four clean/upgrade scenarios on API 35 (32/32 assertions). Upgrades from `2.11.5` (`67`) preserved Light theme and Left-hand settings; `2.11.5` left `m.facebook.com/flx/warn/` wrapped while both `2.11.6` builds unwrapped the real `/flx/warn/` link to `https://dizavikend.hr/`, preserved external `?s=`/`?variant=` parameters, unwrapped `l.facebook.com/l.php`, kept unsafe `javascript:` targets wrapped, and emitted zero release Logcat lines.

### Distribution on December 23, 2026

[GitHub v2.11.6](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.11.6) was published at 2026-12-23T17:44:38Z with remote asset digest matching the verified local APK. Google Play Console accepted the `2.11.6` (`68`) Production release for a 100% rollout across all 178 targeted countries/regions (`21,603` supported Android devices); Publishing overview and Production track show `In review` with Managed publishing off (`v2.11.5` remains live until review completes and auto-publishes). F-Droid auto-update will pick up tag `v2.11.6` on its own build schedule.

## v2.11.5 / 67 - Pipeline, security and reliability hardening - December 23, 2026

- Full debug and release unit suites passed with 997 tests each (zero failures, errors, or skips).
- Full cold Android 15 (API 35) instrumentation run completed 304/305 tests on `v2.11.5` (`versionCode` 67), with a single transient headless-AVD focus flake (`RootViewWithoutFocusException` in `MainActivityHistoryTest#testClearAllHistory`); isolated re-run of `MainActivityHistoryTest` passed 10/10, and the preceding full cold API 35 run on the identical functional pipeline (`1daebcb`) passed 305/305 with zero failures, errors, or skips.
- Release lint completed with 50 warnings and zero errors. REUSE 3.3 compliance passed across 1,939/1,939 files.
- Coverage spans embedded `https://` preservation (including Wayback Machine), uppercase-scheme and prose/fragment URL extraction, Private Link Guard phase-wide sensitivity tracking and deferred cleaner caching, zero release Logcat output, strict Google Search and `out.reddit.com` redirect unwrapping, narrowed Amazon ASIN canonicalization with regional `m.amazon.*` preservation, Custom Rules pre-transaction limits and chunked multi-part backup recovery, lossless `RuleEditorActivity` draft restoration, bounded single-pass RE2J templates, pure Kotlin Base64URL decoding, single-owner edge-to-edge WindowInsets, off-main-thread `ShareActivity` stream reading and SAF I/O, atomic immutable `ProxyRoster`/`CleanerRegistry` snapshots, Material Components 1.13.0 stable, and Jetifier disabled.
- Zero Android permissions and 100% offline processing remain unchanged; `androidx.activity:activity-ktx` was added and unused `androidx.preference` was removed. No database schema migration was required.

### Signed release verification

- GitHub APK SHA-256 `0704360e153a550979acdb37df3705beaf737431d338ac65ff72a1a4d430fb89` (built from fresh clone of mirror tag `v2.11.5` @ `5847408a97fca3754f0ef86b20bd482dbdac9a93`; no Play dependency metadata, ownership token, or baseline profile).
- Play AAB SHA-256 `acddf27646ed8977636b90575b47a79f85f980a95764b6e2b1106b9b624231ef` (built from root commit `2e42fbcee4f8870e605f6038726cd948ce5ffeda`).
- Play universal APK SHA-256 `a2484c3d6b57b509e5f1f3296f887ff636f1d6d040e20a40b40cea945b218a58`.
- The root Play bundle and fresh-clone GitHub APK contain package `com.fixupxer`, version `2.11.5` (`67`), minSdk `21`, targetSdk `36`, and zero requested permissions. Release signing matched the project certificate (`78:E3:69:50:96:3A:98:EA:39:FE:30:B9:55:C2:73:64:E1:87:FE:CA:85:A1:AF:6A:D1:09:87:D1:5F:18:EC:2F`).
- The independent Linux F-Droid build used upstream `fdroiddata` revision `a6663f2bdc1d88169359c8c0c03e837745ee9f60` and recipe SHA-256 `a216bb96ee16a4572686d1538f2bc4aaa98e091c22976ae9f9558154e37dd803` (unsigned APK SHA-256 `c10830685a01bdfec05aa7493a7554330a623e25263e97a1f8c81a31eb162024`). `fdroidserver.common.verify_apks` passed, and after signature copying the APK matched the GitHub APK byte for byte (`0704360e153a550979acdb37df3705beaf737431d338ac65ff72a1a4d430fb89`).
- The signed mirror APK and AAB-derived Play universal APK passed all four clean/upgrade scenarios on API 35 (32/32 assertions). Upgrades from `2.11.4` (`66`) preserved Light theme and Left-hand settings; `2.11.4` corrupted `m.amazon.co.uk` to `www.amazon.com` while both `2.11.5` builds preserved `m.amazon.co.uk`, embedded `https://` Wayback Machine paths, `/-/en/dp/` canonicalization, and `/gp/video/detail/` non-product paths with zero release Logcat lines.

### Distribution on December 23, 2026

[GitHub v2.11.5](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.11.5) was published at 2026-12-23T10:28:36Z with remote asset digest matching the verified local APK. Google Play Console accepted the `2.11.5` (`67`) Production release for a 100% rollout across all 178 targeted countries/regions together with the updated English (`en-US`) full store description (Auto Backup accuracy); Publishing overview and Production track show `In review` with Managed publishing off. F-Droid auto-update will pick up tag `v2.11.5` on its own build schedule.

## v2.11.4 / 66 - Cleaner vxTwitter and FxTwitter links - December 5, 2026

- Full debug and release unit suites passed with 882 tests each. All 303 instrumentation tests passed on a cold Android 15 (API 35) emulator. There were no failures, errors or skips.
- Release lint completed with 43 warnings and zero errors.
- The cleaner tests cover both legacy hosts, future sharing fields, idempotence, selected media, raw fragments, encoded FxEmbed Horizon options and special-route fallback. The processing matrix covers conversion on and off and cleaning disabled. The Android Share test covers conversion with a viewer option and fragment.
- The release changes offline URL processing. No Android permission, dependency or data migration was added.

### Signed release verification

- GitHub APK SHA-256 `fe3680fa85b35652d01dfedf74a0ffd1381393f63796cc8ea83eac4749a5ae50`.
- Play AAB SHA-256 `0f869543bebb93de4820a45282528681474e0cb91a776cf6b713d9e04d1e0488`.
- Play universal APK SHA-256 `74f8a16e7b512a209b39d7909a97f6965bde9ab97565b19eac63297019c1243c`.
- The root Play bundle and fresh-clone GitHub APK contain package com.fixupxer, version 2.11.4 (66), minSdk 21, targetSdk 36 and zero requested permissions. Release signing matched the project certificate.
- The independent Linux build used fdroiddata revision `8d1bea33926d297f6c68c15f7732991d14864b44` and the recipe with SHA-256 `81a6368c9fa78a49d07a74288c2b465ffd7354dad7ca66dea8bec9fd392e4fbd`. After signature copying, the APK matched the GitHub APK byte for byte.
- The signed mirror APK and AAB-derived installation passed all four clean/upgrade scenarios on API 35. Upgrades from 2.11.3 preserved settings. Android Share retained the reported sharing field on both previous builds and removed it on both final builds. The FxEmbed viewer option and fragment survived in the output.

## v2.11.3 / 65 — Cleaner Reddit permalinks — December 2, 2026

- Full debug and release unit suites passed with 879 tests each. All 303 instrumentation tests passed on a cold Android 15 (API 35) emulator. There were no failures, errors or skips.
- Release lint completed with 43 warnings and zero errors. The previous release recorded the same warning count.
- Coverage includes removal of reported and previously unknown query fields, idempotence, disabled cleaning, preserved encoded thread controls, fragments, comment selection and reader/search/media fallback.
- The release changes offline URL processing. No Android permission, dependency or data migration was added.

### Signed release verification

- GitHub APK SHA-256 `31a952fad67a363df5d9444f0d7b4ac06232fd404d3e4e2633ec3dac259b3cef`.
- Play AAB SHA-256 `c17b9100708ddfa3bd6982f9b920543803178dce74599fbdac6211969b986bbd`.
- Play universal APK SHA-256 `19fdc2d671710ee23570e6a7a9179842b4390afb354bd9ebe551355c657f5513`.
- The root Play bundle and fresh-clone GitHub APK contain package com.fixupxer, version 2.11.3 (65), minSdk 21, targetSdk 36 and zero requested permissions. Release signing matched the project certificate.
- The independent Linux build used fdroiddata revision `f0a986ecf0cf588cfa39494418f32d5707f6b2ad` and the recipe with SHA-256 `6c1244c6b3d8861bec3a9ca1454ee4cc9a68979ecd7e543a78ec6d42547da02a`. After signature copying, the APK matched the GitHub APK byte for byte.
- The signed mirror APK and AAB-derived installation passed all four clean/upgrade scenarios on API 35. Upgrades from 2.11.2 preserved settings. Android Share returned the bare post permalink for the reported input and kept supported controls and anchors in the comment and search fixtures.

### Distribution on December 2, 2026

[GitHub v2.11.3](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.11.3) was published at 2026-12-02T14:07:35Z. Its APK digest matches the verified local binary. Google Play Console accepted the 2.11.3 (65) Production release for a full rollout across all previously targeted countries, together with the English full-description update. The console showed Changes in review, with managed publishing off. The public F-Droid catalogue still recommended version code 64 when checked after the GitHub release.

## v2.11.2 / 64 — Clipboard previews follow Link Guard — November 10, 2026

The shared URL clipboard policy marks a clip sensitive only when Link Guard
finds sensitive data in the final copied URL. Ordinary links omit the flag.
Main/Share manual Copy, Auto-copy, History and Browser copy use the same policy.
Auto-copy still pauses for remaining findings or incomplete processing.

### Source verification

- Full unit gates: **876 debug + 876 release**, zero failures/errors/skips.
- Release lint: **0 errors / 43 warnings** (same warning count as v2.11.1).
- Full cold API35 instrumentation: **303/303**, zero failures/errors/skips.
- Clipboard regression assertions cover ordinary YouTube/X URLs, sensitive final
  URLs and sensitive-to-ordinary replacement through Main/Share, History and
  PostClean. Robolectric covers API21, 24, 29, 32 and 33; API35 Auto-copy checks
  assert actual flag absence, including after frontend conversion, and retained
  marking for manual copying after a Link Guard warning.
- F-Droid icon visually checked and byte-identical to the root store icon.
  Store descriptions reviewed and remain accurate; Help/privacy copy updated.
- No physical-device or Gboard-specific acceptance run is claimed.

### Final artifacts and distribution

Root AAB source: `de58f0538a3ad69f41bf78e5720d92c3eb56de23`. Mirror annotated tag `v2.11.2`
points to `66eb45a1df7505abdf3dc42bf39842ff0d60aee1`. The GitHub APK was built from this tag in a fresh
Windows clone. Both channels pass signing, package/version, minSdk21/targetSdk36
and zero-permission checks. Play ownership is present only in Play artifacts;
the mirror APK excludes ownership and dependency metadata. No baseline profiles.

| Artifact | SHA-256 |
|---|---|
| Google Play AAB | `3f42ef805128277fe4b3b4016c8891e2b8ab82a5789f77976f09d87101de16d0` |
| GitHub APK | `babd40503569ccbdbbfa2649767c8be17b3addf2e6293204b65d64334e344a7e` |
| AAB-derived universal APK | `50beeaaf37e11f9bd56e5eddf1c861cb2ae4d965d0f0a09a4f346a8d64aeed15` |

Independent Linux/F-Droid rebuild: **PASS**, using the live upstream recipe
at fdroiddata revision `f0821d59553e872a11d43f8b21672289e9f999b2`. The actual prebuild, srclib
and postbuild steps were applied. F-Droid verification, apksigcopier comparison
and signature-copied byte identity all pass against the final signed APK.

Final signed acceptance: **4/4 channel/install combinations, 122 passed assertions**,
zero skips or cleanup errors, API35. Both the mirror APK and the AAB-derived
universal APK were tested as clean installs and same-channel upgrades from
v2.11.1. Installed bytes match the recorded artifacts; upgrades preserve theme
and Auto-copy preferences. Tests read the actual clipboard value and sensitive
metadata through an offline fixture after app copying. Main manual Copy,
History's copy button and Share history selection, Share manual/Auto-copy,
Link Guard's automatic-copy block and manual override, Process Text preview,
and Browser copy all pass. Ordinary output has no sensitive key; detected
final output retains it. No physical-phone or Gboard-specific run is claimed.

[GitHub v2.11.2](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.11.2) was published on November 10, 2026
at 2026-11-10T15:47:42Z. The published APK digest matches the verified artifact.
The remote annotated tag resolves to the tested mirror source commit above.

Google Play Production release **FixupXer v2.11.2 / 64** was submitted on
November 10, 2026 for **100% rollout** in all 178 existing target countries.
The Console accepted submission and shows **Changes in review**; its automated
quick checks were still running at verification. Managed publishing remains off,
so publication is automatic after approval. **Play availability is not yet confirmed.**
F-Droid's later tag ingestion, verification and catalogue publication remain
external steps; the independent reproduction does not imply catalogue availability.

[Issue #14](https://github.com/NeatCode-Labs/fixupxer/issues/14#issuecomment-6772046795) received an explanation and apology for incorrectly
marking every copied URL as sensitive, and was closed as completed at 2026-11-10T15:54:06Z.

---

## v2.11.1 / 63 — Clearer Share action setting — November 5, 2026

The option is now **Skip result screen & share**, with a description explaining
the skipped result screen and review fallback. The two full-width choices stack
vertically and wrap at larger font sizes. Preference keys, saved choices, URL
processing, permissions and dependencies are unchanged.

### Source verification

- Full unit gates: **875 debug + 875 release**, zero failures/errors/skips.
- Release lint: **0 errors / 43 warnings**.
- Full cold API35 instrumentation: **303/303**, zero failures/errors/skips.
- Local debug UI checks confirmed the full label at normal size and at 320dp
  width/font200% in dark mode, persistence after restart, and a native sharesheet
  containing the cleaned URL. Final signed-artifact checks are recorded below.
- Help anchors and all eight draft workflow examples validated. Store limits
  checked; canonical Help and the local review copy use the approved name.
- F-Droid listing icon visually checked and byte-identical to the root icon.
- No physical-device run is claimed for this version. The earlier v2.11.0 phone
  results remain historical evidence, not a fresh v2.11.1 test.

### Final artifacts and distribution

Root AAB source: `1e9c959e1e60b61774fbb416e4f05c41acdbea42`. Mirror annotated tag `v2.11.1`
points to `e032b1e67435ce329a6038d185ca673aa118434d`. The GitHub APK was built from this local tag
in a fresh Windows clone. Both channels pass signing, package/version,
minSdk21/targetSdk36 and zero-permission checks. Play ownership is present only
in Play artifacts; the mirror APK excludes ownership and dependency metadata.
All final artifacts exclude optional nondeterministic baseline profiles.

| Artifact | SHA-256 |
|---|---|
| Google Play AAB | `4aded98bcb881de3b6d67bdfa84362900b063d2f2e75e65e1d4953ad72910788` |
| GitHub APK | `2e392139633b3103db854611d24262bbbe51eb8893bd33e27b10830465ac43ff` |
| AAB-derived universal APK | `2814e1af82408788b60fa2fb1d7f057593a920b4f7c3a414bb2be6a8e407cef0` |

Independent Linux/F-Droid rebuild: **PASS**, using the current upstream recipe
at fdroiddata revision `2083131272d171b69cbf8f7ceabe4cde7c996ce1`. The recipe's prebuild,
srclib and postbuild steps were applied. F-Droid verification and apksigcopier
comparison passed; the Linux APK with copied signature is byte-identical to
the signed GitHub APK.

Final signed-artifact acceptance: **4/4 channel/install combinations,
282 passed assertions**, no skips or cleanup errors, API35. Both the mirror
APK and AAB-derived universal APK were tested as clean installs and same-channel
upgrades from v2.11.0. Installed bytes match their recorded hashes. Upgrade
preserves the enabled Share choice, Light theme and left-handed layout; clean
installs default to Show result. The exact new label is shown in vertically
joined full-width choices, including at 320dp width with font200% in dark mode.
Actual chooser/receiver checks cover cleaned, unchanged and converted links,
cancellation, Link Guard and invalid input, Auto-copy ordering, switching back
to Show result, and rotation without replay. No phone run is claimed.

Distribution status recorded November 5, 2026:

- [GitHub v2.11.1](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.11.1) published at 2026-11-05T21:10:59Z.
  The public APK digest matches the verified artifact above; the public tag
  still points to the tested mirror source commit.
- Google Play Production **100% rollout**, existing 178 countries: submission
  accepted, Console status **Changes in review** at 2026-11-05T21:16:44.328Z.
  Google's automated quick checks were still running before review proceeds.
  The only submitted changes are v2.11.1 and the en-US full description.
  Managed publishing remains off; approval triggers automatic publication.
  **Availability of v2.11.1 on Google Play is not yet confirmed.**
- F-Droid tag/release input is published and the independent local rebuild
  passed. F-Droid's later catalogue ingestion and publication remain pending.

---

## v2.11.0 / 62 — Share after-clean action — November 5, 2026

Ordinary Android Share can now open the native sharesheet automatically with
the final processed URL. **Show result** remains the default. **Open share menu**
is opt-in and independent of Browser mode, Process Text preview and Auto-copy.
Link Guard findings, incomplete processing and dispatch failures retain the
result for manual review. A consumed request cannot reopen the chooser; when
both options are enabled, Auto-copy runs before the chooser opens.

### Source verification

- Full unit gates: **875 debug + 875 release**, zero failures/errors/skips.
- Release lint: **0 errors / 43 warnings** (same warning count as v2.10.0).
- Full cold API35 instrumentation: **303/303**, zero failures/errors/skips.
- New ShareAutoShareTest: **6/6 on API35 emulator and 6/6 on Samsung S23 Ultra,
  Android 17 / API37**. Tests cover ClipData, new requests, no result inflation,
  conversion, Auto-copy, default-off/internal preview, Link Guard/recreation and
  malformed/multiple input. Unit tests also cover stale/cancelled requests,
  failed dispatch, manual edits, backup compatibility and API21/23 chooser fallback.
- Actual native sharesheet checks passed on emulator and phone: cleaned URL
  delivered to a disposable offline receiver, already-clean URL, cancellation,
  Link Guard review, invalid input, and final clipboard content when Auto-copy
  is enabled. Cold-start video samples show the source app followed by the
  native sharesheet, without a FixupXer result/splash flash. Samsung's own
  clipboard confirmation remains visible when Auto-copy is on.
- The initial harness incorrectly recreated an already handed-off one-shot
  Activity and read the clipboard before input focus. Corrected tests inspect
  the view at dispatch and read clipboard from a focused window. Android logs
  confirm the denied operation was a clipboard read; real receiver checks pass.
- A supplemental older Espresso subset on API37 encountered its unsupported
  InputManager.getInstance reflection and was stopped. Its other failures
  exposed a test setup that inherited Open share menu; ShareAutoCopyTest now
  explicitly selects Show result. This is not a claimed API37 full-suite pass.
  The mandatory full suite is the passing API35 run above.
- F-Droid icon visually checked and byte-matches the root icon. Store/help/privacy
  copy and backup documentation updated. Incremental Leon review is recorded in
  THIRD_PARTY_PROVENANCE.md; no URL-cleaning rules or permissions changed.

### Final artifacts and distribution

Root AAB source: `548bfb6db20ee0838a05a2fd9d659656c8bc4aa3`. Mirror annotated
tag `v2.11.0` points to `fbbf661674d77fbe01773021ee6d28c59eb8295a`.
The GitHub APK was built from that local tag in a fresh Windows clone.
All artifacts pass signature, package/version, minSdk21/targetSdk36 and zero-permission
verification. Play ownership is present only in Play artifacts; the mirror APK
excludes ownership and dependency metadata.

The first candidate failed reproducibility only in baseline.prof. Optional ART
profile generation was disabled using the documented F-Droid workaround; the
final artifacts contain no baseline profiles. Unit/lint and the full cold
instrumentation gate were checked again after this build-only repair.

| Artifact | SHA-256 |
|---|---|
| Google Play AAB | `8309928a8cefed34c07e864ba01f830b9e3fb5c1c16e4d70b117ed2ba4a08453` |
| GitHub APK | `04b17f633622c2949b87f604f672df11432bddf2c00ace4db29975d7c7b9b19f` |
| AAB-derived universal APK | `888f00a28047f821bf4227acd6366349aa009b4c07b33507667fe291a13f0064` |

Independent Linux/F-Droid rebuild: **PASS**. The current upstream recipe
at fdroiddata revision `5a798000250a196176fde3df7a78e8a843aded4b` was
applied with its prebuild, srclib and postbuild steps. F-Droid verification
and apksigcopier comparison passed; the Linux APK with the copied signature
is byte-identical to the signed GitHub APK.

Final signed-artifact acceptance: **4/4 channel/install combinations, 266 passed assertions**,
API35. Clean installs and same-channel upgrades from v2.10.0 were tested
for the mirror APK and AAB-derived universal APK. Installed bytes match
the recorded hashes. Upgrades preserve Light theme and left-handed layout;
the new option defaults to Show result. Actual native chooser/receiver checks
cover cleaned, already-clean and converted URLs, self-exclusion, cancellation,
Link Guard, malformed/multiple input, Auto-copy plus sharing, and switching
back to Show result.
The native chooser also survived rotation and cancelled without replay.

The new code was tested on the physical phone in a separate debug installation because
its production Play app uses a different Google signing certificate. Its
production data was preserved; the original clipboard was restored and all
temporary phone packages were removed. No lower-API device run is claimed;
API21/23 chooser fallback is covered by Robolectric.

GitHub v2.11.0 was published on November 5, 2026 at 16:40 UTC.
The published asset digest matches the verified signed APK; the remote annotated
tag resolves to the tested mirror source commit above.

Google Play Production v2.11.0 / 62 and the updated en-US full description were
submitted on November 5, 2026 (confirmed at 16:45 UTC), with a 100% rollout across
the existing countries. Console shows **Changes in review** with automated quick
checks still running. Managed publishing remains off, so approved changes publish
automatically. Play availability is not yet confirmed. F-Droid ingestion and
catalogue publication are also pending external processing.

Issue #13 was thanked and closed as completed:
https://github.com/NeatCode-Labs/fixupxer/issues/13#issuecomment-6663702830

---

## v2.10.0 / 61 — Auto-copy shared links — November 4, 2026

Optional Share-only auto-copy is off by default. It copies the final action URL
after successful processing, including already-clean links and changed final
results after explicit frontend changes or Link Guard parameter removal. Share
stays open. Remaining Link Guard findings and incomplete processing suppress
automatic copying, with an explanation and manual Copy still available.
Cancellation and request generations reject stale/intermediate results; rotation
does not replay a consumed copy. Backups include the preference and older files
restore it as off. No URL-cleaning rules or permissions changed.

### Source verification

- Full unit gates: **860 debug + 860 release**, zero failures/errors/skips.
- Release lint: **0 errors / 43 existing warnings**; warning signatures match v2.9.5.
- Full cold API35 instrumentation: **297/297**, zero failures/errors/skips.
- After strengthening negative clipboard checks to wait for a specific terminal
  UI state, the six ShareAutoCopyTest cases passed again (**6/6**). Only test code
  changed after the full run. An initial compilation issue and an incorrect
  expected error string in the stricter test harness were corrected; neither
  required a production-code change.
- Coverage includes cancellation, latest-request selection, coalesced reprocessing,
  recreation/new intent, clipboard failure/feedback, Link Guard, incomplete
  pipelines, invalid/multiple input, timeout and backup compatibility/rollback.
- Play/F-Droid descriptions updated. The 512x512 F-Droid icon was visually checked
  and matches the root image. Léon catalog review is in THIRD_PARTY_PROVENANCE.md.

### Final artifacts

Root AAB source: `e519952546219751ef92760c12f92433e5d70ae6`. Subsequent root changes
are test/report-only. Mirror annotated tag `v2.10.0` points to
`0763b35d518ab175d761a6f957b18fc83ddd8db1`. The GitHub APK was built from that local tag in a fresh
Windows clone. All three artifacts pass signature, package/version, API21/36
and zero-permission verification. Play ownership is present only in the Play
artifacts; the mirror APK excludes ownership and dependency metadata.

| Artifact | SHA-256 |
|---|---|
| Google Play AAB | `d0a5f5c38747e1b20ff2cdd9a7c0261faa0a9a182e5b59af85ef6c4298ae6f51` |
| GitHub APK | `9510139412b113a1b4673de2ae7e9c8896db2af03a19459bdbf0f917360e2028` |
| AAB-derived universal APK | `4905e336cd5ea20c131bcd31593b48a481a4814df7d4540f35e65242d4e4ac84` |

Independent Linux/F-Droid rebuild: **PASS**. Upstream fdroiddata revision
`dd69750cadfd8e32ec9345e72f3ca3426c47903a`, recipe SHA-256
`b4a54d32db9ba0b5317c9edb167feb236dd16586b30a4a8b053c604b5ea52e70`. Current prebuild, srclib and postbuild steps
were retained. F-Droid verification and apksigcopier comparison passed; the Linux
APK with copied signature is byte-identical to the signed GitHub APK.

Final signed-artifact acceptance: **4/4 channel/install combinations,
74/74 assertions**, API35. Clean installs and same-channel upgrades from
v2.9.5 were tested for the mirror APK and AAB-derived universal APK; installed
bytes match the recorded hashes. Upgrades retain Light theme and left-handed
layout. Real foreground clipboard probes verify OFF behavior, cleaned and
already-clean links, frontend conversion/change, Link Guard suppression and
manual Copy, invalid input, and turning the option off again. Share remains open.

No physical-phone run was performed for this release. Lower-API clipboard behavior
is covered by unit/Robolectric tests, not a new lower-API device run.

### Distribution

GitHub [v2.10.0](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.10.0) published at 2026-11-04T15:05:19Z.
The uploaded APK digest matches the verified local APK. The public tag points
to the tested source commit above; later documentation commits do not move it.

Google Play release 37, **2.10.0 / 61**, submitted for **Production / 100%**
in the existing countries at 2026-11-04T15:10:03.304Z. Publishing overview shows
**Changes in review**, with quick checks still running. The submission contains
only the full rollout and updated en-US full description. Managed publishing
remains off, so publication follows Google's approval automatically. This is
confirmation of submission, not confirmation that the update is already live.

Issue [#12](https://github.com/NeatCode-Labs/fixupxer/issues/12) was answered and
closed as completed. F-Droid's external ingestion/build/publication remains
unconfirmed; the local independent recipe/reproducibility gate passed.

---

## v2.9.5 / 60 — Instagram app routing fix — October 29, 2026

Native app selection now respects Android's effective enabled-component state.
Instagram's manifest-disabled handler can be enabled at runtime; rejecting its
raw manifest bit caused a valid native route to fall through to the browser.
Queries still exclude genuinely disabled components, and exported/application
enabled checks remain. URL cleaning itself is unchanged.

Full unit gates passed: **849 debug + 849 release tests**, zero failures, errors
or skips. Release lint: **0 errors / 43 warnings**. New API28/33 regressions cover
runtime-enabled, unexported, application-disabled and absent candidates, plus
the exact cleaned Reel handoff without launching the configured fallback browser.

The full cold API35 instrumentation gate passed **291/291 tests**, with zero
failures, errors or skips. The reported Reel was also verified in the real
Instagram app on an Android17 phone using the separate debug build. Final signed
artifact verification is recorded below. minSdk/targetSdk remain 21/36; API28/33
regressions run under Robolectric. The physical phone evidence is separate from
final release-artifact checks.

Play and F-Droid descriptions were reviewed and remain accurate without changes.
The 512x512 F-Droid icon was visually checked and matches the root image hash.
All 43 release lint warning signatures match v2.9.4. Final artifact and
distribution evidence is recorded below.

### Final artifacts and verification

Root build source: `22132f0f0f532adae9368d9c70410094a64cf308`. Mirror annotated tag `v2.9.5`:
`8e997b3c31d52cdee4643a6eb7a12ef551b1dee8`. The GitHub APK was built from this local tag in a fresh
Windows clone. All artifacts pass signature, package/version, API21/36 and
zero-permission checks. Play ownership is present only in Play artifacts; the
mirror APK excludes Play ownership and dependency metadata.

| Artifact | SHA-256 |
|---|---|
| AAB-derived universal APK | `cd0af01b2e87cff9a920044af09d514ad27927fd58a3220b9a69560c09c6f037` |
| Google Play AAB | `3666881e6cb0d73d2380a1f2c5b43fb5258120f17199502e321089f1a2410b23` |
| GitHub APK | `e229e742cee8aeeadb9e1faefa0707c697b34a0eda9182ea1c2dfc8bca7ec1d4` |

Independent Linux/F-Droid rebuild: **PASS**. Upstream fdroiddata revision
`f531a4c0cd363262720512de1b9546fb829bc03f`, recipe SHA-256
`90e7d6f76253e7204a794c1beb731ba2c0330e3f2f3675aabf508472142c0514`.
The current prebuild, srclib and postbuild steps were retained. F-Droid verification
and apksigcopier comparison passed; the Linux APK with copied signature is
byte-identical to the signed GitHub APK.

Final signed-artifact checks: **4/4 channel/install combinations, 72/72 assertions**,
API35. Clean installs and channel-matched upgrades from 2.9.4 pass for the mirror
APK and AAB-derived universal APK; installed hashes match. Both upgrades retain
Light theme and left-handed layout. The unchanged 2.9.4 baseline reproduces the
browser fallback in both channels with the same effective component state.

The exact reported Reel and its already-clean form reach the offline native
receiver with fresh intent receipts. A disabled handler falls back to
the configured browser without advancing the native receipt. Main Copy and
Share handoffs retain the exact cleaned URL. The synthetic receiver declares its
handler disabled in the manifest and enables it through its own PackageManager
API, matching the real Instagram condition. These final-artifact tests do not
assert Instagram network/content availability. Separate physical-phone debug
verification opened the Reel in the real Instagram app on Android17.

Preliminary baseline attempts stopped in the external test environment:
an emulator shell restriction, a stale command-output expectation, and ADB
disconnects/truncated reads during Play APK identity checks. The offline
fixture/driver was corrected; the emulator was cold-restarted, and installed APK
identity was verified with a full adb pull and SHA-256 before rerunning the Play
checks. Production sources and signed artifacts were unchanged. Failed evidence
is retained.

GitHub [v2.9.5](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.9.5) was published at
`2026-10-29T20:25:37Z`. The remote annotated tag resolves to the tested mirror
commit, and the published APK digest matches the local verified artifact.

Google Play submission acceptance was verified at `2026-10-29T20:29:40.668Z`:
version 2.9.5 / 60, **Production, 100% rollout**, all existing 178 countries.
Only the prepared Production release was submitted. Console status is
**Changes in review**, with automated quick checks still running. Managed
publishing remains off; publication follows Google's approval automatically.
Availability of 2.9.5 on Google Play is **not yet confirmed**. No new build or
version bump is needed to continue checking this submission. F-Droid catalogue
ingestion remains a separate external step.

## v2.9.4 / 59 — X post link cleanup — October 28, 2026

Complete first-party X/Twitter post permalinks remove rotating share parameters
and fragments, retaining existing functional options and photo/video path selectors.
Special/incomplete routes, unexpected authorities and proxy URLs use selective cleanup.

Required gates passed: **840 debug + 840 release unit tests**, **291/291 full API35
instrumentation tests**, no failures, errors or skips. Release lint: **0 errors /
43 existing warnings**. New regressions cover arbitrary/encoded/duplicate share keys,
path and authority boundaries, functional options, Main/Share/Browser processing,
conversion on/off, Clean Tracking off and idempotence. A device regression exercises
the reported URL through Share with conversion enabled.

Two initial device attempts were stopped after finding obsolete test fixtures:
an X post fragment expectation and arbitrary parameters used to measure custom-rule
phase order. Fragment preservation is now checked on a proxy URL; the phase-order
fixture uses functional options so all three phases remain asserted. Production
code was unchanged by these test corrections. Both failed logs are retained.
The final full run used a cold isolated Pixel_API_35_Play, API35, four cores and
3 GiB RAM. Configured support remains API21–36; other API levels were not executed.

Play and F-Droid descriptions were reviewed and updated within their limits. The
512x512 F-Droid icon was visually checked and matches the root store image hash.
Final artifact and distribution evidence is recorded below.
These offline checks do not establish X content availability or Telegram rendering.

### Final artifacts and distribution

Root build source: `7685397e5cdcedcf6fb7f7f9d5091fe1a801724a`. Mirror annotated tag `v2.9.4`:
`79de9fa0622dc4bbe2a988c3927204a303279f10`. The APK was built from that local tag in a fresh
Windows clone before publication.

| Artifact | SHA-256 |
|---|---|
| GitHub APK | `90c6a409c73c9228c6cfbade4cb19d2f604d3feb3df457bf2d5c00b05072c443` |
| Play AAB | `3dc295e80f05efd17e3353815b86205ddcb99a14b85a4ea8560365cbd3dd949d` |
| AAB-derived universal APK | `d5d8b49a40d228781b00d99f587e7ecdba93f2c92b91f42e5feac807040906f7` |

All three artifacts pass release certificate, package/version, API21/36 manifest
and zero-permission checks. Play ownership is present only in Play artifacts;
the mirror APK excludes Play ownership and dependency metadata.

Independent Linux/F-Droid rebuild: **PASS**, upstream fdroiddata
`838a63f414e61f0c059029770c28115a219af704`, recipe SHA-256
`d259718843f3b2c49e1184d0bf294d50f083fd90af1c9af5a55279f0061fa3be`. Current prebuild, srclibs and postbuild steps
were retained. F-Droid verification and apksigcopier comparison passed; the Linux
APK with copied signature is byte-identical to the GitHub APK.

Final signed-artifact UI checks: **4/4 channel/install combinations**, **48/48 checks**,
API35. The reported X URL and future parameter names are cleaned through Main,
Share and Browser. Local receiver receipts verify Copy, Share and Open handoffs.
Search and incomplete routes, proxy options, photo selection and language options
are preserved; legacy routes and idempotence pass. Clean installs and channel-matched
upgrades from 2.9.3 pass. Both upgrades retain Light theme and left-handed layout.
Installed APK hashes match the artifacts. The 2.9.3 baseline reproduces the unremoved
`a` parameter in both channels. These offline checks do not prove X content
availability or Telegram rendering; Play installation uses an AAB-derived universal APK.
All 43 lint warning signatures match the preserved v2.9.3 report, with no additions.

GitHub [v2.9.4](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.9.4) was published at
`2026-10-28T12:05:26Z`; the remote tag and published APK digest match the
verified source and artifact. F-Droid catalogue ingestion remains an external step.
Google Play accepted the Production 100% submission in the existing 178 countries
at `2026-10-28T12:19:56.652Z`. Console status: **Changes in review**, with
automated quick checks still running. Managed publishing remains off; publication
will follow Google's approval. Availability of v2.9.4 on Google Play is not yet confirmed.
The submission includes only this release and its en-US full-description update.
The existing live listing was preserved apart from the X/Instagram cleanup sentence;
the local Play description was reconciled with that live text. Release notes use the
existing en-US locale and two plain-text bullets (172 Unicode characters before the final line break).

## v2.9.3 / 58 — Instagram Story link cleanup — October 17, 2026

Canonical individual Instagram Story permalinks now remove the full query and
fragment, including future sharing parameter names. Story Highlights, incomplete
routes and proxy URLs retain selective cleanup. Post carousel selection is preserved.

Required gates passed: **832 debug + 832 release unit tests**, **290/290 full API35
instrumentation tests**, with zero failures, errors or skips. Release lint:
**0 errors / 43 warnings**. Five new unit test methods cover the reported Story,
future parameter names, path/authority boundaries and Main/Share/Browser processing
with optional conversion and idempotence. Existing full device coverage was rerun.

The device gate used a cold isolated Pixel_API_35_Play on emulator-5556, four CPU
cores, 3 GiB RAM and software rendering. Executed device coverage is API35;
configured support remains API21–36. The reported URL failed before the fix and
passes the new canonical tests. These checks do not establish Instagram content
availability or Telegram delivery.

Play and F-Droid descriptions were reviewed; the F-Droid description now mentions
individual Story cleanup. The existing 512x512 F-Droid icon was visually checked.
Final signed-artifact checks and distribution are recorded below.

### Final artifacts and distribution

Root build source: `37f82c98a1b1588606f912b6d932d3fb9b6b2b9b`. Mirror annotated tag `v2.9.3`:
`2c33004fb2b23de4e84c652741802656c048ceed`. The APK was built from that local tag in a fresh
Windows clone before publication.

| Artifact | SHA-256 |
|---|---|
| GitHub APK | `00bc9dad89e4860672a2f7d14469dda746f4e56c48d7479055c6be24a5e76a04` |
| Play AAB | `2d0dcdc35cec486e7f97249e58eb4c4829ca096f22cafdea59bc9dfbff1d4e27` |
| AAB-derived universal APK | `01a1d0877682ae82020f9763c4a12a68b2f6dd2f10512e3779654524e6e6ac7a` |

All three artifacts pass release certificate, package/version, API21/36 manifest
and zero-permission checks. Play ownership is present only in Play artifacts;
the mirror APK excludes Play ownership and dependency metadata.

Independent Linux/F-Droid rebuild: **PASS**, upstream fdroiddata
`8d335105b1c4e603261af5c5863f8085a51a5e9a`, recipe SHA-256
`ec513ec31d46bc79dbb86faa7ecd2e3e3d1e922b83c242ee82b39096637e0dff`. Current prebuild, srclibs and postbuild steps
were retained. F-Droid verification and apksigcopier comparison passed; the Linux
APK with copied signature is byte-identical to the GitHub APK.

Final signed-artifact UI checks: **4/4 channel/install combinations**,
**44/44 checks**, API35. The exact reported Story and future
parameter names are cleaned through Main, Share and Browser; local receiver
receipts verify Copy, Share and Open handoffs. Highlights, incomplete paths and
proxy options remain intact; post carousel selection and Story idempotence pass.
Clean installs and channel-matched upgrades from 2.9.2 pass. Both upgrades retain
Light theme and left-handed layout. Installed APK hashes match the artifacts.
Baseline 2.9.2 reproduces the unremoved srtk parameter in both channels.
These offline checks do not prove Instagram content availability or Telegram
rendering, and the local Play installation uses an AAB-derived universal APK.

The first artifact smoke attempt stopped at a Pixel Launcher ANR on the old
2.9.2 baseline before exercising the fix. Its failure snapshot is retained.
The complete artifact checks were repeated on a fresh isolated AVD; release
code and signed artifacts were unchanged.
The external driver also initially expected a proxy hostname to remain unchanged
with conversion off. Main already reverses known proxy domains in that mode.
The expectation was corrected and verified on both the 2.9.2 baseline and 2.9.3;
query and fragment preservation remains asserted.

[GitHub v2.9.3](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.9.3) was published at 2026-10-17T22:08:19Z.
The remote tag resolves to the tested commit and the public asset digest matches.
Google Play: Version 2.9.3 / 58 was submitted for Production, 100% rollout in all 178 targeted countries. Verified at 2026-10-17T22:11:45.0113078Z: Publishing overview shows Changes in review, with automated quick checks still running. Managed publishing remains off, allowing automatic publication after approval. Availability on Google Play is not yet confirmed.
F-Droid publication remains subject to its external update/build cycle.


## v2.9.2 / 57 — Simpler Conversion History — October 9, 2026

Removed the external Help row from the shared Conversion History dialog in Main
and Share. History controls, Settings Help and the central guide remain available.

Required gates passed: **827 debug + 827 release unit tests**, **290/290 full API35
instrumentation tests**, zero failures, errors or skips. Release lint: **0 errors /
43 warnings**. No new unit/instrumentation tests were added for this small UI removal;
the existing full suites were rerun, including History and Settings Help coverage.

The first debug run hit an input-validation timeout in an unchanged draft-input
test. All three tests in that class passed in isolation; the full unit/lint rerun
passed without changing production or test code. The first failure is retained
as diagnostic evidence and is not counted as a successful gate.

The full device gate used a cold isolated Pixel_API_35_Play on emulator-5556,
software rendering, four CPU cores and 3 GiB RAM. API35 is the executed device
coverage; configured SDK support remains API21–36. Final signed-artifact checks
and distribution are recorded below.

Play and F-Droid descriptions were reviewed and remain accurate. The F-Droid
512x512 icon was visually checked and matches the root store image byte-for-byte.

### Final artifacts and distribution

Root build source: `27b18a33dc69afd695b03485b291000358d43ea4`. Mirror annotated tag `v2.9.2`:
`61bc6db911b8431ac504da7cac4e737fbc9fb5c7`. The APK was built from that local tag in a fresh
Windows clone before publication.

| Artifact | SHA-256 |
|---|---|
| GitHub APK | `ef0a73741cac5d246e64cb5800c29ab186e347467395cefc6b2a37afbfb7c3c1` |
| Play AAB | `58d74e2de080c800fec22474694566d00b698755d937968b74ada73ca8a2880c` |
| AAB-derived universal APK | `f92322d0c53ba13e3f903aea7f3c378702754d72f55cb933ba02e87adb9dbfc9` |

All three artifacts pass the expected release-certificate, package/version,
API21/36 manifest and zero-permission checks. Play ownership is present only in
Play artifacts; the mirror APK excludes Play ownership and dependency metadata.

Independent Linux/F-Droid rebuild: **PASS**, upstream fdroiddata
`0895a57ef84c83c8b38a8fc325c546acb9cd2552`, recipe SHA-256
`8bc87ccabca43f53be55896acab7950dc2abd15434f46738fcd2549fbe26bf5d`. Its current prebuild, srclibs and postbuild
steps were retained. F-Droid verification and apksigcopier comparison passed;
the Linux APK with copied signature is byte-identical to the GitHub APK.

Final signed-artifact UI checks: **4/4 channel/install combinations**,
**26/26 checks**, API35. Main and Share History dialogs no longer show the Help
row; the remaining History controls and Settings Help are present. Clean installs
and channel-matched upgrades from 2.9.1 pass. Both upgrades preserve a recorded
history entry, Light theme and left-handed layout. Installed APK hashes match
the verified artifacts. Shared sample URLs are cleaned and recorded in history;
these offline checks do not establish external website or server availability.

[GitHub v2.9.2](https://github.com/NeatCode-Labs/fixupxer/releases/tag/v2.9.2) was published at 2026-10-09T12:55:32Z.
The remote tag resolves to the tested commit and the public asset digest matches.
Google Play: submission of version 2.9.2 / 57 was accepted on October 9, 2026 at approximately 13:01 UTC for Production, 100% rollout in all 178 targeted countries. Publishing overview shows Changes in review, with automated quick checks still running. Managed publishing remains off, allowing automatic publication after approval. Availability on Google Play is not yet confirmed.
F-Droid publication remains subject to its external update/build cycle.


## v2.9.1 Instagram canonical-post coverage — October 9, 2026

The full API35 suite passes **290/290** tests. The added ShareActivity regressions
exercise reported and arbitrary rotating parameters with conversion off and on;
MainActivity verifies carousel preservation under the revised query policy.
Unit coverage: **827 tests per debug/release variant**, twelve more than v2.9.0.
Zero failures, errors or skips. Release lint: zero errors / 43 warnings.
Final signed artifacts pass all four channel/install combinations and 60 exact
URL handoffs, including clean installs and channel-matched 2.9.0 upgrades. Both
upgrades retain Light/Left preferences. BUILD_REPORT.md records hashes and the
independent Linux/F-Droid byte-identical rebuild.

## v2.9.0 final distribution checks — October 3, 2026

All six HelpNavigationTest cases remain included in the passing 287/287 API35
suite, alongside 815 unit tests per variant. Final signed GitHub and AAB-derived
Play APKs additionally passed clean installs and channel-matched 2.8.3 upgrades.
Across four final-artifact runs: 32 exact external URL handoffs, four internal
Browser frontend dialogs, installed-hash checks and preserved Light/Left upgrade
preferences. Settings and Browser screenshots were reviewed for visual hierarchy.
These checks execute on API35 with a local external receiver; the earlier live
Help and owner phone acceptance are separate evidence. BUILD_REPORT.md contains
the final artifact identities and independent F-Droid reproducibility result.

## v2.9.0 phone-test candidate, revision 2 — October 3, 2026

HelpNavigationTest now has six cases. Two additions check explicit external
browser destinations for What's new, the author footer and Donate from both
Main and Share, plus the Disclaimer source link's marker and destination.
Each Share action gets a fresh activity because its noHistory exit is expected.
Outbound intents are intercepted; no donation or remote service request occurs.
The original menu, contextual Help, accessibility-label and unsaved-draft checks
remain in the full suite.

Fresh verification passes **815 debug + 815 release unit tests** and
**287/287 API35 device tests**, zero failures/errors/skips, plus lint with zero
errors and 43 warnings. A cold software-rendered emulator run supersedes the
interrupted system-watchdog attempt; TESTING_REPORT.md records the diagnosis.

Exact signed-APK spot checks cover same-version upgrade from candidate revision 1,
light/dark Settings and Browser card hierarchy, Main/Share menu markers, Donate
wording and live external Help navigation to `#browser-frontends`. These are
API35 emulator checks; physical phone and full channel/API coverage are pending.
No version bump, URL processing, permissions or data schema changes were made.

## v2.9.0 phone-test candidate, revision 1 — October 3, 2026

The app release is pending owner testing. Unified English Help has a table of
contents and stable section links; Main and Share menus and contextual links
open an external browser explicitly. Existing guide URLs retain their original
heading destinations and lead to the matching section of Help.

Fresh gates pass **815 debug + 815 release unit tests** and **285/285 API35
instrumentation tests**, with zero failures, errors or skips. Release lint has
**zero errors and 47 warnings**: 46 pre-existing warnings and one new advisory
that the rule editor exceeds the recommended view count after Help links were
added. The full device suite ran once on a cold Pixel_API_35_Play emulator
with airplane mode enabled and Wi-Fi disabled.

Four new device tests cover Main/Share Help menus, exact external destinations
with the Browser alias enabled, visible/accessibility wording, contextual
Settings/Browser/frontend links and unsaved rule-editor input across background
and resume. These tests intercept outbound intents; they do not prove live
GitHub loading. Share intentionally retains its existing one-shot lifecycle.

The signed mirror APK was built from a fresh local clone of
`ce73d1a31a3aac3251272e41c4d43595adf4a514`; its source matches the tested
snapshot. Package/version (com.fixupxer, 2.9.0 / 55), API21/36, expected release
signer, zero requested permissions and absence of Play-only metadata all pass.
APK SHA-256: `0518d5211c73a750ebbb24e5b049d7e286ee97d27f03b00eb760b608e96ff773`.

The exact APK upgraded the emulator's existing v2.6.7 installation successfully.
Visual checks confirm Main/Share Help menus and the external-link wording/icon
in Settings and Browser mode. Browser mode Help opened the published
`#browser-mode` section in Chrome; Share Help opened the guide's start and
the Share activity finished. These are API35 emulator spot checks, not a
clean-install or complete multi-channel upgrade matrix.

Only the five approved Help/compatibility/README documents are published
(`b0420755441c7032f3d1575d0f07c927b3cdb59a`). Their live Help content matches
the reviewed file. App changes and candidate reports remain local.

No URL-processing behavior, permissions, preference schema or database schema
was changed. Physical-device acceptance is pending. Play AAB generation,
independent Linux rebuilding, Play-channel artifact checks, release tags,
GitHub app release and Play publication are deferred until the owner approves
continuation. This checkpoint is not a completed full release.

## v2.8.3 coverage additions — September 24, 2026

`GuardianTrackingTest` adds six cases; `NytimesTrackingTest` adds four;
`GeneralTrackingCleanerContractTest` adds three cases including a 12-key fixture
matrix. Public-host restrictions are verified through real registry dispatch,
and complete cleaner-service and UrlProcessor paths are exercised. Existing
instrumentation cases remain unchanged. Final artifact coverage and limitations
are recorded in TESTING_REPORT.md.

Fresh full gates pass **815 debug + 815 release unit tests** and **281/281
API35 instrumentation tests**, with zero failures, errors or skips. Release lint
has **zero errors and 46 existing warnings**. The device suite ran
on a cold emulator with airplane mode enabled and Wi-Fi disabled. Source hashes
match the tested code. The app remains offline and declares zero permissions.

## v2.8.2 coverage additions — September 20, 2026

`NativeLaunchResolverTest` adds seven cases with a multi-domain fixture
matrix. `PostCleanRunnerRouteTest` adds six cases for exact canonical intents,
fallback, manual selection and saved-route execution. Its existing candidate
test now requires the source URI for the native package and the proxy URI for
the browser. Existing cancellation, stale-work, reader-policy and Share
exclusion cases remain unchanged.

Fresh full gates pass **802 debug + 802 release unit tests** and **281/281
API35 instrumentation tests**, with zero failures, errors or skips. Release lint
has **zero errors and 46 warnings** (43 existing warnings and three
non-blocking KTX style suggestions on native-URI parsing). Device tests ran on
a cold emulator with airplane mode enabled and Wi-Fi disabled to prevent Play
Store background updates from affecting this offline app suite. Final artifact
handoffs use ordinary networking separately. Source hashes match the tested code.

Final artifact evidence and limits are recorded in TESTING_REPORT.md.

## v2.8.1 coverage additions — September 19, 2026

BrowserTaskCompletionTest adds ten unit cases for ownership and API21
compatibility. BrowserTaskCompletionDeviceTest adds five API23+ cases for
completed-task removal, new identical links, Cancel/Retry and preservation
of launcher/caller tasks. RuleCompilerPatternReuseTest and
CustomRuleEngineCacheTest add ten cases for compilation reuse, isolation,
URL cache invalidation and unchanged validation.

Fresh full gates pass **789 debug + 789 release unit tests** and **281/281
API35 instrumentation tests**, with no failures/errors/skips. Release lint has
**zero errors and 43 existing warnings**. The full device gate ran on a cold
isolated emulator (589s); unit/lint ran serially (105s).
The full device gate uses airplane mode and Wi-Fi off to exclude Play Store
background updates; final artifact handoffs use normal networking separately.
Source hashes match the final tested code.

Final signed-artifact coverage and limitations are recorded in TESTING_REPORT.md.

## v2.8.0 coverage additions — September 14, 2026

Twelve new unit cases cover Browser frontend draft mutations, shared-reference
updates, dormant selections, concurrent changes and preferred-browser delivery,
cancellation and persistence. Full debug and release unit gates each pass
**769/769**, with no failures/errors/skips; release lint has zero errors and
43 warnings.

Two new Android backup codec tests cover absent/null optional preferred-browser
fields, valid package roundtrips and strict JSON value typing. The full cold-boot
API35 device gate passes **276/276**, with no failures/errors/skips. Existing UI
tests now scroll to controls and assert the new Browser Add/Edit actions.
Separate public-UI checks on the exact final signed mirror APK and AAB-derived
Play APK passed after clean installation and same-channel upgrade. Coverage
includes frontend CRUD and draft cancellation, separate selections, preferred
browser handoff/recovery and Always ask. Additional mirror checks cover public
backup export/import, landscape/font scale 1.3 and two real API21 stock-browser
handoffs. `TESTING_REPORT.md` records the bounded matrix and limitations; these
results are distinct from the unit and debug-device gates above.

## v2.7.0 coverage additions — September 13, 2026

New Browser coverage exercises each allowed built-in target and seven custom
platforms through ACTION_VIEW and real clipboard delivery, nine Clean only
platforms, retained failure/Retry state and stale dialog rejection. Backup
device tests use Android JSONObject and isolated SharedPreferences to check
schema-v1 migration, schema-v2 platform maps, imported custom rosters, invalid
selections and retired targets. Pipeline device tests cover current-platform
resolution after POST_CLEAN, redirect reentry, phase order, distinct terminal
statuses and cache namespace/generation isolation.

Unit/integration tests additionally cover atomic preference conflicts and
rollback, host/authority/encoding boundaries, cancelled or incompatible
external routes and Main/Share/Test Lab parity. Tests reset the global roster;
disposable emulator instances preserve the user's existing AVD data.

Final development gates pass **757 debug + 757 release unit/integration tests**
and **274/274 API35 instrumentation tests**, with zero failures/errors/skips.
The three final additions cover theme and Browser preferences during Android
view-state restoration. Lint reports zero errors and 43 warnings. Each final
signed artifact separately passes 300 named external API35 UI checks; see
`TESTING_REPORT.md` and `BUILD_REPORT.md` for channel and evidence boundaries. Earlier
releases below are historical records, not evidence for this candidate.

## v2.6.7 release gate (September 11, 2026)

Version **2.6.7 / code 49** passes **707 debug unit + 707 release unit tests**,
with no failures/errors/skips. Release lint: 0 errors and 40 warnings.
Full API 35 instrumentation passes **241/241**, no failures/errors/skips, after a cold boot with SwiftShader (429.968 seconds).

Delta: **1 unit case** (`UrlPipelineDifferentialTest`) and **1 instrumentation
case** (`ShareActivityTest`) for MailerLite-shaped click-tracking links:
pass-through without operations across MAIN/SHARE/BROWSER, unchanged status
resolution, and the Share screen's exact input plus `No changes made` status.
Six existing status assertions were updated to the new text. Device execution
is limited to API 35; existing Robolectric API coverage is unchanged.

## v2.6.6 release gate (September 9, 2026)

Version **2.6.6 / code 48** passes **706 debug unit + 706 release unit tests**,
with no failures/errors/skips. Release lint: 0 errors and 40 warnings.
Full API 35 instrumentation passes **240/240**, no failures/errors/skips, after a cold boot (386.435 seconds).

Delta: **4 unit cases** (`YouTubeCleanerTest`: 3;
`UrlPipelineDifferentialTest`: 1), plus **1 instrumentation case** in
`ShareActivityTest`. Coverage includes the reported Music link, repeated
`si`/`is` identifiers, preserved playlist/radio/timestamp/unknown parameters,
raw encoding and fragments, host/key boundaries, idempotence and consistent
MAIN/SHARE/BROWSER processing. The Share test checks both output and status.
Device execution is limited to API 35; existing Robolectric API coverage is
unchanged. Playback is outside the evidence supplied by these tests.

## v2.6.5 release gate (September 5, 2026)

Version **2.6.5 / code 47** passes **702 debug unit + 702 release unit tests**,
with no failures, errors or skips. Release lint has 0 errors and 40 warnings.
Full API 35 instrumentation: **239/239 passed** with no failures/errors/skips (395.642 seconds), cold boot with SwiftShader.

Delta: 6 unit tests (`UpdatedCleanersTest`: 5; `UrlProcessorTest`: 1) and 2
instrumentation tests (`MainActivityProxyLabelTest`: 1;
`BidirectionalConversionTest`: 1). They pin the reported `stkn` URL, remove
`ig_rid` with previous share IDs, preserve functional/unknown query data and
fragments, constrain host matching, cover known proxies and assert idempotence.
Share coverage checks both conversion modes; Main checks retained `img_index`.
Device testing is limited to API 35; older clipboard behavior remains covered
by the existing Robolectric tests.

## v2.6.4 release gate (September 5, 2026)

Version **2.6.4 / code 46** passes **696 debug unit + 696 release unit tests**
and **237 instrumentation tests**, with no failures, errors or skips. The full
instrumentation suite ran on a cold-booted `Pixel_API_35_Play` / API 35 in
580 seconds. Release lint reports 0 errors and 40 warnings.

The 32 additional unit cases and 2 additional instrumentation cases are listed
in the implementation delta below. The version bump adds no further cases;
all release checks were rerun against the final version fields.

## Unreleased delta (September 5, 2026)

The current working tree passes **696 debug unit + 696 release unit tests** and
**237 instrumentation tests** on a cold-booted `Pixel_API_35_Play` / API 35.
There are no failures, errors or skipped tests. Version fields remain 2.6.3 / 45;
the release inventories below are historical snapshots.

Compared with the published v2.6.3 inventory, this adds **32 unit cases**:

- `InputValidatorTest`: 10 cases for raw URL component boundaries, valid encoded
  filenames and reserved characters, query/fragment Unicode, malformed escapes,
  authority controls and encoded dot segments.
- `MainActivityInputDraftTest`: 3 cases using the actual text watcher to check
  character-by-character input, unfinished percent escapes and blocked stale
  submission. Validation jobs are awaited; test logging is isolated.
- `UrlClipboardTest`: 11 executed cases across API 21/29/32/33 for Main/Share,
  history and post-clean copy paths, sensitive clip metadata, appropriate
  feedback and clipboard failures.
- `HistoryRepositoryImplTest`: 4 database cases for restoring identity,
  timestamp and order, conflict behavior, insert failures and cancellation.
- `HistoryDialogHelperTest`: 4 cases for delete/clear failures, persistence
  before feedback, and retrying a failed Undo.

`UrlInputValidationTest` adds **2 instrumentation cases** for percent-escape
completion and malformed input submission/paste. Two existing invalid-input
expectations now assert a retained editable draft and disabled Process action.
The full keyboard/orientation suite passes. Device execution is limited to API
35; older clipboard API coverage uses Robolectric.

## v2.6.3 delta (August 20, 2026)

Current verification is **664 unit / 235 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.6.2 release inventory (662 / 235):

- **Added (unit)**: 2 tests for Instagram's renamed share identifier (`igsh` /
  `igshid` → `igsi`). `UpdatedCleanersTest` asserts the reported Reel URL is
  stripped to the bare path, and that `igsi` is removed while `img_index` is
  preserved. Existing `igsh`/`igshid` fixtures are untouched — all three
  parameter names stay on the removal list.
- **Instrumentation**: no changes — the existing suite re-ran green.

## v2.6.2 delta (August 10, 2026)

Current verification is **662 unit / 235 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.6.1 release inventory (659 / 235):

- **Added (unit)**: 3 tests for YouTube's renamed share identifier (`si` →
  `is`, flipped by YouTube in early 2026 to dodge blocklists).
  `UpdatedCleanersTest` asserts `is` is removed from a `watch` URL and from a
  `youtu.be` short URL with `t=` preserved; `YouTubeCleanerTest` additionally
  pins the YouTube Music path where the share identifier is deliberately
  preserved under both spellings. Existing `si` fixtures are untouched — both
  parameter names stay on the removal list.
- **Instrumentation**: no changes — the existing suite re-ran green.

## v2.6.1 delta (July 25, 2026)

Current verification is **659 unit / 235 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.6.0 release inventory (652 / 235):

- **Added (unit)**: `CatalogParameterCleanerTest` pins the exact URL from the
  bug report — `pdp_npi` and `spm` removed while `gatewayAdapt`, `pdp_ext_f`
  and `pvid` survive byte for byte, with a second cleaning pass asserted
  idempotent. `UrlProcessorTest` covers `findFirstValidUrl` percent-encoding
  spaces in a query tail, and still returning null for whitespace before the
  query so the host cannot shift to another domain.
- **Instrumentation**: no additions, but the suite was reworked. Fixed sleeps
  were replaced with the shared `EspressoSupport.awaitAssertion` poller,
  per-class duplicate `waitFor`/`nestedScrollTo` helpers were removed in favour
  of the shared ones, and `animationsDisabled` was enabled in `testOptions`.
  `ReleaseTestSuite.kt` was renamed to `SmokeTest.kt` (it was never a JUnit
  `@Suite`), and a new `@Smoke` annotation marks a 52-test subset for
  development runs. Full-suite runtime went from about 19 minutes to about 10,
  and `SettingsTest.testMaxEntriesValidation` is no longer flaky.
- **Polling caveats learned here**: `awaitAssertion` may only contain
  assertions, never actions, since the lambda re-runs on every poll. Negative
  assertions need a positive anchor first, `ShareActivity` parks a
  "Processing…" placeholder in the result field so weak "not empty" checks pass
  before processing ends (use `awaitProcessedUrl`), and checks that prove a
  value *stays* put keep a bounded fixed wait instead.

## v2.6.0 delta (July 22, 2026)

Current verification is **652 unit / 235 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.5.1 release inventory (642 / 235):

- **Added (unit)**: redacted-history coverage in `LinkGuardRepositoryTest` —
  Reddit `out.reddit.com` token wrapper, Google Ads `pagead/aclk` sig
  wrapper, Substack JWT strip, and a custom `RemoveParams` rule each save
  exactly one redacted entry (safe final URL in both URL fields, sentinel
  conversion type, no token/wrapper-host bytes in captured arguments, cleaner
  cache stays empty); SHARE and BROWSER profile smokes; `previousProcessedUrl`
  dedupe; unchanged-sensitive-URL guard; invalid-final-URL guard through a
  mocked orchestrator. New Robolectric `HistoryAdapterTest` verifies redacted
  labels ("Sensitive input" / "Original URL was not saved" / "Input redacted
  for privacy") and full ViewHolder reset when a normal item recycles the
  holder. One rename: `sensitive input skips history and cleaner cache` →
  `sensitive input and output skip history and cleaner cache`.
- **Instrumentation**: no additions — the existing suite re-ran green with
  the new history behavior.

## v2.5.1 delta (July 22, 2026)

No test additions or removals — v2.5.1 only raises `targetSdk`/`compileSdk`
to 36 (Android 16) and upgrades AGP to 8.9.3. The full inventory below
(642 unit / 235 instrumentation) was re-run green on the new toolchain.
Infrastructure note: `app/src/test/resources/robolectric.properties` now pins
the default Robolectric SDK to 35 (Robolectric 4.14.1 has no SDK 36 runtime);
classes with explicit `@Config(sdk = ...)` are unaffected.

## v2.5.0 delta (July 22, 2026)

Current verification is **642 unit / 235 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.4.1 release inventory (628 / 229):

- **Added (unit)**: retired-frontend preference migration — kkinstagram
  selection moves to the first active Instagram proxy, `convert_facebook`
  forced off only when a retired facebookez selection was actually removed
  without custom replacements, custom-proxy CSV purge, disabled-built-in
  cleanup, idempotency (`RetiredFrontendMigrationPreferenceTest`); backup
  snapshot migration before validation and legacy custom-proxy acceptance
  (`LocalBackupCodecTest`); catalog exclusions and nullable Facebook default
  (`AlternativeFrontendCatalogTest`); reserved/denylisted retired domains and
  roster exclusion (`ProxyRosterTest`); `PlatformToggleHelper` empty-state
  (`PlatformToggleHelperTest`); updated conversion/matrix/share expectations
  for retired domains (`InstagramProxySelectionTest`,
  `MultiPlatformConversionTest`, `UrlProcessorMatrixTest`,
  `HostBoundaryRegressionTest`, `ShareViewModelTest`).
- **Added (instrumentation)**: `FrontendSettingsActivityTest` — Settings >
  Alternative frontends screen: nine platform rows with live state, picker
  dialog launch, selection persistence, browser-privacy preference isolation.
- **Updated (instrumentation)**: retired-domain expectations — old
  facebookez/kkinstagram links receive generic tracking cleaning only and are
  no longer platform-detected (`BidirectionalConversionTest`,
  `ShareActivityTest`, `UrlValidationImprovementsTest`,
  `InstagramProxyPreferenceTest`, `CustomProxyDialogTest`).

The versioned v2.4.1 release inventory remains below.

## v2.4.1 delta (July 21, 2026)

Current verification is **628 unit / 229 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.4.0 release inventory (607 / 228):

- **Added (unit)**: fragment pseudo-query preservation across conversion
  paths (X reader forward/reverse, fixupx normalization, Reddit host swap,
  youtu.be, Farside reverse, real query + fragment, trailing `#`) and
  Facebook frontend retargeting incl. lookalike-host boundary
  (`MultiPlatformConversionTest`); Open self-interception predicate
  (`BrowserViewGateTest.shouldRedirectSelfOpen`); `CompletedViewTransaction`
  SavedStateHandle roundtrip/recreation plus in-flight `browserViewResult`
  cache semantics — awaiter cancellation, same-URL reuse, different-URL
  replacement (`MainViewModelTest`, extended `TestUrlRepository`).
- **Added (instrumentation)**: `BrowserViewRecreationTest` — Browser VIEW
  intent + `ActivityScenario.recreate()` restores the Ask dialog and keeps
  exactly one history row.
- **Updated**: `SettingsTest.testBackNavigation` stabilized against the
  bottom-sheet settle exit animation.

The versioned v2.4.0 release inventory remains below.

## v2.4.0 delta (July 20, 2026)

Current verification is **607 unit / 228 instrumentation tests**, all passing
on `Pixel_API_35_Play`. Delta vs the v2.3.0 release inventory (380 / 201):

- **Added (unit)**: local-backup codec/manager incl. rollback-marker recovery
  (`LocalBackupCodecTest`, `LocalBackupManagerTest`), backup ViewModel theme
  acknowledgement (`SettingsBackupViewModelTest`), Browser alias transaction
  and reconcile (`BrowserAliasTransactionTest`), view-gate semantics
  (`BrowserViewGateTest`), settings/browser status resolvers
  (`SettingsStatusResolverTest`, `BrowserSettingsStateResolverTest`,
  `BrowserDefaultStatusTest`), remembered-route persistence and invalidation
  (`RememberedRoutesPreferenceTest`), history limits and legacy migration
  (`HistoryPreferencesTest`, `HistoryDialogHelperTest`), tracking-cleaning
  invariant (`TrackingCleaningInvariantTest`), browser privacy targets and
  recovery (`BrowserPrivacyEndToEndTest`,
  `BrowserConversionDefaultsRecoveryTest`), bottom-sheet dialog behavior
  (`AnimatedBottomSheetDialogTest`, `BottomSheetLayoutTest`,
  `SavedAppChoicesLayoutTest`), configuration status summary
  (`ConfigurationStatusSummaryTest`), dominant-hand layout helpers
  (`DominantHandLayoutHelperTest`, `DominantHandPreferenceTest`,
  `SmartFooterHelperTest`).
- **Added (instrumentation)**: `SettingsRegressionTest` (backup/restore and
  Browser navigation surfaces), `DominantHandLayoutInstrumentedTest`; expanded
  `SettingsTest`, `BrowserModeTest`, and `ProxyPickerDialogTest` for the
  dedicated Browser mode screen, privacy readers, and saved app choices.
- **Updated**: repository suites for always-on tracking cleaning and
  pending-legacy history trimming (`LinkGuardRepositoryTest`,
  `PostCleanRunnerRouteTest` programmatic dialog dismissal).

The versioned v2.3.0 release inventory remains below.

## Overview
This document is the canonical test inventory (unit, instrumentation, and URL conversion matrix) covering all major features through v2.3.0. v2.3.0 adds selective Bilibili and Yahoo/Guce cleaning plus GeoRiot/Geniuslink and LinkSynergy/Rakuten offline redirect unwrapping while retaining the keep-unknown, zero-permission offline model.

Test-suite delta vs v2.2.0 (380 unit / 201 instrumentation, both 100% passing):
- **Updated**: `CatalogParameterCleanerTest.kt` — Bilibili removes only `vd_source`, `seid`, `share_source`, and `copy_link`; `from`, unknown/duplicate raw tokens, fragments, valid subdomains, and lookalike hosts are covered.
- **Updated**: `GeneralTrackingCleanerContractTest.kt` — exact case-insensitive removal of `guccounter`, `guce_referrer`, and `guce_referrer_sig`, with near-match names preserved.
- **Updated**: `OfflineRedirectCleanerTest.kt` — exact GeoRiot/LinkSynergy hosts and paths, single-decode behavior, registry multi-pass destination cleaning, fragment pseudo-query rejection, invalid ports/escapes/whitespace, unsafe duplicate semantics, case-sensitive destination keys, and raw `+`/query/fragment preservation.
- **Unchanged**: 201 instrumentation tests exercise the full existing UI, Browser, Share, Process Text, conversion, history, theme, accessibility, responsive-layout, and zero-permission regressions; v2.3.0 adds no UI or manifest surface.

Test-suite delta vs v2.1.0 (370 unit / 201 instrumentation, both 100%):
- **Added**: `LinkLeakAnalyzerTest.kt` — credential/e-mail/JWT/token-parameter/coordinate detection across URL components, one-time percent-decode semantics, false-positive guards, and no raw values in findings.
- **Added**: `LinkGuardRepositoryTest.kt` — ephemeral processing: sensitive inputs bypass the cleaner cache, history writes are skipped on input/output findings, and cache keys created during a run are evicted on output-only findings (including keys created after PRE_CLEAN custom rules).
- **Added**: `HostBoundaryRegressionTest.kt` + `GeneralTrackingCleanerContractTest.kt` — label-boundary host matching (lookalike domains, domains inside paths/queries) and the narrowed universal-tracker contract.
- **Added**: `CatalogParameterCleanerTest.kt` + `GoogleMapsCleanerTest.kt` — the 14 data-driven platform rules and Google Maps coordinate canonicalization.
- **Added**: `OfflineRedirectCleanerTest.kt` — six wrapper families, strict single percent-decode, HTTP(S)-only targets, non-wrapper URLs untouched.
- **Added**: `BlueskyConversionTest.kt` — bsky.app ↔ fxbsky.app post conversion (path/query/fragment preserved), profile URLs excluded, go.bsky.app unwrapping, history classification.
- **Added**: `ChangeOperationTraceTest.kt` — internal operation trace: ordering, cold/warm cache equality, `MAX_CHANGE_OPERATIONS` cap, non-sensitivity (no URLs/values in operations).
- **Added**: `ProcessTextViewModelTest.kt` (unit) + `ProcessTextActivityTest.kt` (instrumentation) — editable single-URL inline replace (`RESULT_OK` + `EXTRA_PROCESS_TEXT`), read-only/prose/multi-URL forward to Share preview, cancel on empty input, conversion-toggle on/off behavior.
- **Added**: `RuleVectorRunnerTest.kt` — isolated vector evaluation (no history/cache/prefs), exact raw comparison, evaluation-profile selection.
- **Added**: `RuleExampleInferenceTest.kt` — RemoveParams and ExtractRedirect inference, all-or-nothing duplicate handling, ambiguity/encoding-change/no-op rejection reasons.
- **Updated**: `CustomRuleRepositoryTest.kt` — activation gate on save/toggle/import, failing imports become disabled drafts, `vectorFailures` scoping per import mode.
- **Updated**: `CustomRulesUiTest.kt` — test-vector editor UI (add/run-all/limit), activation-gate dialogs, Teach-from-example card inference flow.
- **Updated**: cleaner/processor/matrix suites for the keep-unknown contract (unknown parameters survive), `CleanerCatalog` as the canonical test cleaner list, and host-boundary conversions.

Test-suite delta vs v2.0.0 (273 unit / 194 instrumentation, both 100%):
- **Added**: `UrlPipelineDifferentialTest.kt` — frozen master-off baseline, raw URL preservation, intended-difference allow-list, redirect hop/cycle limits.
- **Added**: `CustomRuleEngineTest.kt`, `RuleBundleCodecTest.kt`, `CustomRuleRepositoryTest.kt`, and `CustomRulesPreferenceTest.kt` — scopes/actions/phases, RE2/J validation, versioned bundles, atomic import/rollback, deterministic ordering, and default-off behavior.
- **Added**: `CustomRuleMigrationTest.kt` — Room schema 1→2 migration preserves history and creates custom-rule tables.
- **Added**: `CustomRulesUiTest.kt` — Settings entry, add/save, templates, empty/list states, editor back behavior, and navigation-safe Add rule positioning.
- **Added**: `CustomRulesPerformanceTest.kt` — 200-rule cold/warm Share-profile performance budget.
- **Added**: `ManifestPrivacyTest.kt` — merged app manifest must declare zero permissions.
- **Updated**: `SettingsTest.kt`, `MainActivityHistoryTest.kt`, `OfflinePerformanceTest.kt`, and existing responsive/accessibility suites for the redesigned Rules, Rule Editor, History, Settings, and dialog layouts.

v2.0.0 test-suite delta vs v1.7.2 (252 unit / 190 instrumentation, both 100%):
- **Added**: `MainViewModelTest.kt` (unit) — result statuses incl. `CLEANED_AND_CONVERTED`, `onUrlChanged` stale-result invalidation vs. retention, validation-error reason mapping (`MULTIPLE_URLS` vs `OTHER`), loading/action-URL state.
- **Added**: `ShareViewModelTest.kt` (unit) — platform flag detection, duplicate identical share-text guard, `reprocessAfterProxyChange()`, `setNoSharedText()` error surfacing, error-branch state reset.
- **Added**: `ResultStatusTest.kt` (unit) — status resolution: `ALREADY_CLEAN` vs `CLEANED` under subdomain normalization, `CONVERTED` with lookalike proxy domains, `CLEANED_AND_CONVERTED`, malformed URL fallback.
- **Added**: `UrlDiffHelperTest.kt` (unit) — exact parameter-set strikethrough comparison, fragment handling, `applyStrikesInPlace` scenarios.
- **Added**: `ThemePreferenceTest.kt` (unit, Robolectric) — theme default/round-trip, corrupted-value fallback to System, `ThemeHelper` → `AppCompatDelegate` mapping.
- **Added**: `ThemePickerTest.kt` (instrumentation) — default selection, persisting a selection, picker state restored from a pre-seeded preference.
- **Updated**: `MainActivityProxyLabelTest.kt` (result-card placeholder assertions), `UrlInputValidationTest.kt` (reason-aware error messages), `ReleaseTestSuite.kt` (async timing), plus layout-driven assertion updates across the UI suites for the new flow design.

Test-suite delta vs v1.7.1 (211 unit / 186 instrumentation, both 100%):
- **Updated**: `UpdatedCleanersTest.kt` (+4 `RedditCleaner` cases) — `out.reddit.com` destination extraction from `url=` (%-encoded and plain), wrapper without `url=` returned intact (server-side redirect token preserved), ordinary reddit.com post cleaning unaffected.
- **Updated**: `InputValidatorTest.kt` (now 22 cases) — host-agnostic redirect acceptance: Reddit `out.reddit.com` and Facebook `l.facebook.com/l.php?u=` wrappers, generic single URLs with nested query URLs on any host; second protocol glued into the *path* still rejected; obsolete "nested URL on non-Google host rejected" case removed (behaviour intentionally generalized).
- **Updated**: `UrlProcessorTest.kt` — new end-to-end `reddit outbound wrapper is unwrapped and destination cleaned` case.

Test-suite delta vs v1.7.0 (v1.7.1, 202 unit / 186 instrumentation, both 100%):
- **Added**: `InputValidatorTest.kt` (unit, 18 cases) — first dedicated suite for `InputValidator`. Google-redirect acceptance (plain nested URL, %-encoded destination, no-www, regional `google.co.uk`, nested `www.` destination, encoded-space destination), exemption integrity (whitespace-separated URL pairs still rejected — even when the first URL is a Google redirect; glued URLs still rejected; nested URL on a non-Google host still rejected), and baseline behaviour (plain/tracking/Google-Search URLs accepted, encoded control chars rejected, raw control chars + zero-width chars stripped, encoded-dot attack rejected, overlong input rejected).
- **Updated**: `UrlProcessorTest.kt` — new `google url wrapper cannot smuggle extra urls` case: `GoogleSearchCleaner` extracts only the single `url=`/`q=` destination, so URLs smuggled into other wrapper params are dropped (this property is what makes the validator exemption safe).

Test-suite delta vs v1.6.0 (v1.7.0, 183 unit / 186 instrumentation, both 100%):
- **Added**: `TikTokProxySelectionTest.kt` (unit, 28 cases) — forward conversion tiktok.com → each of the four fixed proxies with host-prefix preservation (`www.`/`vm.`/`vt.`/`m.` kept in both directions), cross-proxy swaps, legacy `vxtiktok.com`/`tiktxk.com` auto-migration (toggle ON → active proxy, OFF → tiktok.com), no-op when already on target, backward conversion for all known proxies, dirty-URL cleaning + conversion, `isTikTokUrl` detection incl. the kktiktok/vxtiktok "contains tiktok.com" substring edge.
- **Added**: `CustomTikTokProxyTest.kt` (unit, 15 cases) — `TikTokProxyStore` state (set/reset/active/allKnown), normalization/format validation (delegated to the shared logic), reserved-domain rejection in both containment directions incl. **cross-platform** reservations (TikTok store rejects Instagram/Twitter/Facebook families; `InstagramProxyStore` now rejects TikTok domains), duplicate detection, conversions with a custom proxy (forward, reverse, cross-swap with fixed proxies, detection only while registered), `TikTokCleaner` matching + tracking-param stripping on custom proxy links.
- **Added**: `TikTokProxyPreferenceTest.kt` (instrumentation, 15 cases) — default is `tnktok.com`; all four fixed proxies persist; invalid stored value falls back to default; legacy `vxtiktok.com`/`tiktxk.com` stored values migrate to default; custom proxy add/duplicate/select/remove with store sync and fallback-on-delete; custom list survives PreferencesManager recreation; TikTok and Instagram custom rosters are independent.
- **Updated**: `BidirectionalConversionTest.kt` — new TikTok section (6 scenarios): tiktok.com → tnktok.com with `www.` kept, tnktok.com → tiktok.com reversion (toggle OFF), `vm.` short-link conversion, legacy vxtiktok migration, dirty URL cleanup + conversion, "Nothing to do!" when toggle OFF on a clean tiktok.com link.
- **Updated**: `UrlProcessorMatrixTest.kt` — 12 TikTok rows (toggle ON/OFF × clean/dirty × tiktok.com/proxy/legacy, vm. prefix row); `UrlProcessorTest.kt` — 4 TikTok cases adapted from community PR #5.

Test-suite delta vs v1.5.1 (v1.6.0):
- **Added**: `CustomInstagramProxyTest.kt` (unit, 18 cases) — `InstagramProxyStore` state (set/reset/active/allKnown), input normalization (protocol/`www.`/path/query/fragment stripping), hostname-format validation, reserved-domain rejection (both containment directions), duplicate detection, and `UrlProcessor` conversions with a custom proxy (forward, reverse, cross-swap with fixed proxies, no-op, detection, `InstagramCleaner` matching + `igshid` stripping).
- **Added**: `CustomProxyDialogTest.kt` (instrumentation, 5 cases) — fixed roster + "Add custom proxy…" row present in the chooser; selecting `kkinstagram.com` updates the label; invalid input shows the inline error and keeps the input dialog open; reserved domains rejected; full add → select → delete flow including fallback to the default proxy after deleting the selected custom proxy.
- **Updated**: `InstagramProxyPreferenceTest.kt` — `kkinstagram.com` stored value now *stays valid* (test inverted vs v1.4.8; `eeinstagram.com` still migrates); new custom-proxy cases (add persists + syncs store, duplicate add is a no-op, custom selectable, unknown domain not selectable, remove syncs store, removing the selected proxy falls back to default, custom list survives PreferencesManager recreation).
- **Updated**: `InstagramProxySelectionTest.kt` — kk is an active Backup target (forward conversion, no-op, cross-swap, revert), ee remains the only legacy proxy; `InstagramProxyStore.reset()` in `@Before`/`@After` (the store is global state — every test touching it must reset).
- **Updated**: `UrlProcessorMatrixTest.kt` — kk rows reclassified as active backup, ee legacy rows added, new `vxtwitter.com` rows (→ fixupx ON / → x.com OFF) and Facebook rows including `fb.com` (v1.6.0 fix) and `m.facebook.com`.
- **Updated**: all unit test setups constructing `CleanerService` — the unused `PreferencesManager` constructor parameter was removed.

v1.4.8 refreshed the Instagram proxy roster and introduced bare-hostname conversion; v1.6.0's active roster is `toinstagram.com`, `adamlikes.men` (Primary) + `instagram7.com`, `kkinstagram.com` (Backup) + custom proxies. `eeinstagram.com` remains detected for auto-migration.

## v1.4.9 Test Stabilization
- [x] `SettingsTest` conversion-defaults tests now use deterministic `NestedScrollView` scrolling instead of flaky Espresso `scrollTo()`.
- [x] `BrowserModeTest.testActionModeSelection` checks effective visibility state for the priority section instead of requiring the section to be inside the current viewport.
- [x] `ApiCompatibilityTest` closes `ActivityScenario` instances deterministically to avoid emulator/process lifecycle crashes.
- [x] Full `connectedAndroidTest` completed with 0 failures on `Pixel_API_35_Play`.

## Instagram Proxy Selection Tests (v1.4.8, extended v1.6.0)

### InstagramProxyPreferenceTest.kt (instrumentation)
- [x] Default proxy is `toinstagram.com` (= `Constants.INSTAGRAM_DEFAULT_PROXY`)
- [x] Setting toinstagram.com persists
- [x] Setting adamlikes.men persists
- [x] Setting instagram7.com persists
- [x] Setting kkinstagram.com persists (active again since v1.6.0)
- [x] Invalid stored value falls back to default
- [x] `kkinstagram.com` stored value stays valid (v1.6.0 — inverted from the old migration test)
- [x] Legacy `eeinstagram.com` stored value migrates to default
- [x] Custom proxy: add persists + syncs `InstagramProxyStore`
- [x] Custom proxy: duplicate add is a no-op
- [x] Custom proxy: can be selected; unknown domains cannot
- [x] Custom proxy: remove syncs store; removing the selected proxy falls back to default
- [x] Custom proxies survive PreferencesManager recreation (app-restart simulation)

### CustomProxyDialogTest.kt (instrumentation, v1.6.0)
- [x] Chooser lists all fixed proxies (incl. kkinstagram.com) + "Add custom proxy…" row
- [x] Selecting kkinstagram.com updates the "Active:" label
- [x] Invalid domain shows inline error; input dialog stays open
- [x] Reserved domain (e.g. fixupx.com) rejected with inline error
- [x] Add → select → delete custom proxy flow; deletion of the selected proxy falls back to the default

### CustomInstagramProxyTest.kt (unit, v1.6.0)
- [x] Store state: set/get/reset, `activeProxies()` = fixed + custom, `allKnownProxies()` adds legacy
- [x] Normalization: strips protocol, `www.`, path/query/fragment, whitespace, uppercase
- [x] Format validation: valid hostnames/subdomains accepted; spaces, missing TLD, illegal chars, >253 chars rejected
- [x] Reserved domains rejected in both containment directions (instagram/twitter/facebook families)
- [x] Duplicate detection against current custom list
- [x] Conversions: instagram.com → custom, custom → instagram.com (toggle OFF), custom ↔ fixed cross-swaps, no-op when already on target
- [x] Detection: `isInstagramUrl` recognizes custom proxy only while registered; `InstagramCleaner` matches + strips `igshid`

### MainActivityProxyLabelTest.kt (instrumentation)
- [x] Instagram URL shows "Active: toinstagram.com." by default
- [x] Changing pref to adamlikes.men updates label on relaunch
- [x] Changing pref to instagram7 updates label on relaunch
- [x] Facebook URL keeps toggle container visible but hides proxy row
- [x] **v1.5.1**: Clicking "Change." opens the inline dialog (not Settings) and updates the label in place; MainActivity stays in the foreground; Processed URL field stays empty when no Process tap preceded
- [x] **v1.5.1**: When a Processed URL already exists for an Instagram input, picking a different proxy auto-refreshes the Processed URL field with the new proxy (parity with Share)

### ShareActivityProxyLabelTest.kt (instrumentation)
- [x] Instagram share shows "Active: toinstagram.com." by default
- [x] Share uses adamlikes.men when preference is set
- [x] Clicking "Change." opens inline dialog (not Settings) and updates the label in place

### InstagramProxySelectionTest.kt (unit)
Forward / reverse / cross-proxy / no-op / dirty / `www.` stripping / sub-prefix stripping / legacy auto-migration / `isInstagramUrl` coverage. All assertions explicit via `Constants.*_DOMAIN` references — no string literals duplicated across tests.

## Prior Coverage (unchanged)

## Running the Tests

To run all Android instrumentation tests, use:
```bash
# With emulator running (Pixel_API_35_Play)
./gradlew connectedAndroidTest

# Or specifically for debug variant
./gradlew connectedDebugAndroidTest
```

## Test Files and Coverage

### 1. **HistoryDatabaseTest.kt** [x] ACTIVE
Tests the Room database functionality for URL history:
- [x] Insert and retrieve history entries
- [x] Multiple entries with proper ordering
- [x] Delete individual entries by ID
- [x] Delete all history
- [x] Trim history to keep only newest entries
- [x] Facebook prefix removal verification

### 2. **ShareActivityTest.kt** [x] ACTIVE
Tests the Share Activity functionality:
- [x] Instagram URL conversion (toggle ON/OFF)
- [x] Twitter/X URL conversion (toggle ON/OFF)
- [x] Facebook URL conversion with prefix removal
- [x] "Nothing to do" message for already clean URLs
- [x] Dirty URL cleaning while preserving domain preference
- [x] Share and Copy button functionality
- [x] Toggle visibility based on URL type
- [x] Multiple URLs rejection
- [x] Invalid URL handling
- [x] History recording on share

### 3. **BidirectionalConversionTest.kt** [x] ACTIVE
Comprehensive tests for bidirectional URL conversions:
- [x] **Instagram**: clean/dirty × instagram.com / active proxy / legacy proxy × toggle ON/OFF (v1.4.8)
- [x] **Twitter/X**: clean/dirty × x.com/fixupx.com × toggle ON/OFF
- [x] **Facebook**: clean/dirty × facebook.com/facebookez.com × toggle ON/OFF
- [x] **TikTok** (v1.7.0): clean/dirty × tiktok.com / tnktok.com / legacy vxtiktok.com × toggle ON/OFF, `www.`/`vm.` prefix preservation
- [x] **"Nothing to do"** scenarios for all platforms
- [x] **Edge cases**: mixed case, fragments, fxtwitter.com
- [x] **All prefix removals**: m., web., www. for Facebook

### 4. **MainActivityHistoryTest.kt** [x] ACTIVE
Tests the History dialog and related UI:
- [x] History button visibility
- [x] History dialog opening
- [x] RecyclerView display with entries
- [x] Long press to delete entries
- [x] Clear all history functionality
- [x] Copy/Share buttons in history items
- [x] Donate button in footer
- [x] History dialog dismissal
- [x] URL validation with history feature

### 5. **UrlValidationImprovementsTest.kt** [x] ACTIVE
Tests the improved URL validation logic:
- [x] Facebook story.php URLs not falsely rejected
- [x] URLs with multiple query parameters accepted
- [x] URLs with dots in query parameters accepted
- [x] Actual multiple URLs still rejected
- [x] Glued URLs without space rejected
- [x] URLs with file extensions accepted
- [x] URLs with port numbers accepted
- [x] Alternative domains (facebookez, fixupx, toinstagram, adamlikes, instagram7, legacy kkinstagram for migration) recognized

### 6. **SettingsTest.kt** [x] ACTIVE
All tests now active:
- [x] About dialog display
- [x] History toggle in settings dialog
- [x] Max history entries dialog and validation  
- [x] Back navigation (close dialog)
- [x] Max entries validation (min/max values)
- [x] History disabled stops recording

### 7. **UrlInputValidationTest.kt** [x] ACTIVE
Tests URL input validation:
- [x] Glued URLs rejection
- [x] Zero-width space attack prevention
- [x] URL-encoded dot attack prevention
- [x] Control character attack prevention
- [x] Valid URL acceptance
- [x] Multiple protocols rejection
- [x] Unicode normalization handling
- [x] Process button functionality
- [x] Empty input handling

### 8. **BrowserModeTest.kt** [x] ACTIVE
Tests browser integration functionality:
- [x] Browser mode toggle functionality
- [x] Action mode selection (Ask vs Priority)
- [x] Action priority configuration
- [x] Browser mode independent from main toggles
- [x] Conversion defaults handling
- [x] VIEW intent handling
- [x] Menu items order
- [x] Settings activity browser mode toggle

### 9. **AccessibilityTest.kt** [x] ACTIVE
Tests accessibility compliance:
- [x] Content descriptions for all buttons
- [x] Main activity accessibility
- [x] Color contrast verification

### 10. **ResponsiveDesignTest.kt** [x] ACTIVE
Tests responsive design implementation:
- [x] Portrait orientation layout
- [x] Landscape orientation layout
- [x] Orientation changes
- [x] Small screen size adaptation

### 11. **TouchTargetTest.kt** [x] ACTIVE
Tests touch target compliance:
- [x] Button touch targets meet 48dp minimum
- [x] Clickable text views accessibility

### 12. **KeyboardNavigationTest.kt** [x] ACTIVE
Tests keyboard navigation:
- [x] Input field keyboard handling
- [x] Paste button functionality
- [x] Navigation flow between elements
- [x] Empty state validation

### 13. **OfflinePerformanceTest.kt** [x] ACTIVE
Tests performance and offline functionality:
- [x] Offline functionality verification
- [x] App startup time testing
- [x] URL processing performance
- [x] Memory usage testing
- [x] History performance testing

### 14. **ApiCompatibilityTest.kt** [x] ACTIVE
Tests API compatibility:
- [x] Current API level compatibility
- [x] Minimum SDK compatibility
- [x] Configuration changes handling
- [x] Material Design components
- [x] Theme compatibility

### 15. **SmokeTest.kt** [x] ACTIVE
Tests core app functionality:
- [x] App launches successfully
- [x] Core URL processing
- [x] Release configuration
- [x] All platform conversions
- [x] History feature
- [x] Copy/Share buttons

### 16. **SmartFooterTest.kt** [x] ACTIVE
Tests smart footer functionality:
- [x] Footer visibility
- [x] Footer content verification
- [x] Footer clickability
- [x] Scroll view positioning

### 17. **ShareActivityNoDuplicatesTest.kt** [x] ACTIVE
Tests duplicate prevention in share activity:
- [x] Share activity launches and processes URL
- [x] Instagram URL processed without duplicates
- [x] Facebook URL processed without duplicates
- [x] Toggle changes don't cause errors

## Test Dependencies Added
```kotlin
androidTestImplementation("androidx.test.espresso:espresso-contrib:3.5.1") // RecyclerView
androidTestImplementation("androidx.test.ext:junit:1.1.5")
androidTestImplementation("androidx.test:runner:1.5.2")
androidTestImplementation("androidx.room:room-testing:2.6.1") // Room testing
```

## Features Covered

### History Feature [x]
- Room database operations
- History dialog UI
- Long press to delete
- Clear all functionality
- Max entries enforcement (via trimHistory)

### ShareActivity [x]
- All toggle combinations
- URL reprocessing on toggle change
- "Nothing to do" logic
- History integration
- Facebook prefix removal

### URL Validation Improvements [x]
- Query parameter handling
- Domain-only dot counting
- Alternative domain support

### Bidirectional URL Conversions [x] (COMPLETE)
All possible combinations tested:
- Clean → Converted (toggle ON)
- Converted → Original (toggle OFF)
- Dirty → Clean + Converted
- Already correct → "Nothing to do"

### Settings [x]
- History toggle functionality
- History disabled stops recording
- Max entries dialog and validation
- About dialog display
- Back navigation from dialogs

### Facebook Conversion [x]
- Bidirectional conversion
- Prefix removal (m., web., www.)
- Clean URL preservation

## Running Individual Test Classes

```bash
# Run specific test class
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fixupxer.HistoryDatabaseTest

# Run with specific test method
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fixupxer.ShareActivityTest#testFacebookUrlConversionWithToggleOn

# Run the new bidirectional tests
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.fixupxer.BidirectionalConversionTest
```

## Current Test Status
- **Unit Tests**: 211/211 passing
- **Instrumentation Tests**: 186/186 passing (v1.7.2 run on `Pixel_API_35_Play`, ~7m 32s)
- **Test Success Rate**: 100%

## URL Conversion Test Matrix

(Merged from the former `URL_CONVERSION_TEST_COVERAGE.md`; covered primarily by `UrlProcessorMatrixTest.kt`, `BidirectionalConversionTest.kt`, `InstagramProxySelectionTest.kt`, `UrlProcessorTest.kt`, `UrlValidationImprovementsTest.kt`.)

### Instagram Conversions (active + custom + legacy proxy set)
| Original URL | Toggle / Proxy | Expected Result | Test Status |
|-------------|----------------|-----------------|-------------|
| instagram.com | ON + toinstagram | toinstagram.com (default, no www.) | [x] Tested |
| instagram.com | ON + adamlikes | adamlikes.men (no www.) | [x] Tested |
| instagram.com | ON + instagram7 | instagram7.com | [x] Tested |
| instagram.com | ON + kkinstagram | kkinstagram.com (active Backup, v1.6.0) | [x] Tested |
| instagram.com | ON + custom proxy | custom proxy domain | [x] Tested |
| instagram.com + tracking | ON + any proxy | selected proxy (clean) | [x] Tested |
| toinstagram.com | OFF | instagram.com | [x] Tested |
| adamlikes.men | OFF | instagram.com | [x] Tested |
| instagram7.com | OFF | instagram.com | [x] Tested |
| kkinstagram.com | OFF | instagram.com | [x] Tested |
| custom proxy | OFF | instagram.com | [x] Tested |
| kkinstagram.com | ON + other proxy | selected proxy (cross-swap; kk active since v1.6.0) | [x] Tested |
| eeinstagram.com | ON + active proxy | selected active proxy (legacy migration) | [x] Tested |
| toinstagram.com | ON + adamlikes | adamlikes.men (cross-swap) | [x] Tested |
| adamlikes.men | ON + instagram7 | instagram7.com (cross-swap) | [x] Tested |
| instagram7.com | ON + toinstagram | toinstagram.com (cross-swap) | [x] Tested |
| custom proxy | ON + fixed proxy | fixed proxy (cross-swap) | [x] Tested |
| fixed proxy | ON + custom proxy | custom proxy (cross-swap) | [x] Tested |
| toinstagram.com | ON + toinstagram | unchanged (no-op) | [x] Tested |
| adamlikes.men | ON + adamlikes | unchanged (no-op) | [x] Tested |
| instagram7.com | ON + instagram7 | unchanged (no-op) | [x] Tested |
| kkinstagram.com | ON + kkinstagram | unchanged (no-op) | [x] Tested |
| custom proxy | ON + same custom | unchanged (no-op) | [x] Tested |
| www.instagram.com | ON + any proxy | selected proxy, bare hostname (www. stripped) | [x] Tested |
| business.instagram.com | ON + any proxy | selected proxy, bare hostname (sub-prefix stripped) | [x] Tested |

### Twitter/X Conversions
| Original URL | Toggle State | Expected Result | Test Status |
|-------------|--------------|-----------------|-------------|
| x.com | ON | fixupx.com | [x] Tested |
| twitter.com | ON | fixupx.com | [x] Tested |
| x.com + tracking | ON | fixupx.com (clean) | [x] Tested |
| twitter.com + tracking | ON | fixupx.com (clean) | [x] Tested |
| fixupx.com | OFF | x.com | [x] Tested |
| fixupx.com + tracking | OFF | x.com (clean) | [x] Tested |
| fxtwitter.com | ON | fixupx.com | [x] Tested |
| fxtwitter.com | OFF | x.com | [x] Tested |
| vxtwitter.com | ON | fixupx.com (v1.6.0 fix) | [x] Tested |
| vxtwitter.com | OFF | x.com (v1.6.0 fix) | [x] Tested |

### Facebook Conversions
| Original URL | Toggle State | Expected Result | Test Status |
|-------------|--------------|-----------------|-------------|
| facebook.com | ON | facebookez.com | [x] Tested |
| fb.com | ON | facebookez.com (v1.6.0 fix — short domain now converts) | [x] Tested |
| m.facebook.com | ON | facebookez.com (prefix removed) | [x] Tested |
| web.facebook.com | ON | facebookez.com (prefix removed) | [x] Tested |
| www.facebook.com | ON | facebookez.com (prefix removed) | [x] Tested |
| facebook.com + tracking | ON | facebookez.com (clean) | [x] Tested |
| facebookez.com | OFF | facebook.com | [x] Tested |
| facebookez.com + tracking | OFF | facebook.com (clean) | [x] Tested |

### TikTok Conversions (v1.7.0 — active + custom + legacy proxy set)
| Original URL | Toggle / Proxy | Expected Result | Test Status |
|-------------|----------------|-----------------|-------------|
| tiktok.com | ON + tnktok | tnktok.com (default) | [x] Tested |
| tiktok.com | ON + tfxktok | tfxktok.com | [x] Tested |
| tiktok.com | ON + tiktokez | tiktokez.com | [x] Tested |
| tiktok.com | ON + kktiktok | kktiktok.com | [x] Tested |
| tiktok.com | ON + custom proxy | custom proxy domain | [x] Tested |
| tiktok.com + tracking | ON + any proxy | selected proxy (clean) | [x] Tested |
| www.tiktok.com | ON + any proxy | www.<proxy> (prefix KEPT) | [x] Tested |
| vm.tiktok.com / vt.tiktok.com / m.tiktok.com | ON + any proxy | same prefix + <proxy> | [x] Tested |
| tnktok.com / tfxktok.com / tiktokez.com / kktiktok.com | OFF | tiktok.com (prefix kept) | [x] Tested |
| custom proxy | OFF | tiktok.com | [x] Tested |
| active proxy | ON + other proxy | selected proxy (cross-swap) | [x] Tested |
| vxtiktok.com / tiktxk.com | ON + active proxy | selected active proxy (legacy migration) | [x] Tested |
| vxtiktok.com / tiktxk.com | OFF | tiktok.com (legacy revert) | [x] Tested |
| target proxy | ON + same proxy | unchanged (no-op) | [x] Tested |
| kktiktok.com (contains "tiktok.com") | any | detected as proxy, not plain tiktok.com | [x] Tested |

### URL Validation Edge Cases
1. **Facebook Story URLs** — no false positive "Multiple URLs detected" (`https://m.facebook.com/story.php?story_fbid=123`) [x]
2. **Case Sensitivity** — post IDs preserve case (e.g. `DLRNJjEx45S`) [x]
3. **Glued URL Detection** — legitimate URLs with dots not flagged [x]
4. **Query Parameters** — complex queries handled correctly [x]
5. **Google/Gmail Redirect Extraction** — nested destination URLs accepted and cleaned (`https://www.google.com/url?q=...`) [x]

## Notes
- Tests require Android emulator or device; final v1.4.9 verification used `Pixel_API_35_Play`.
- Emulator animations should be disabled for stable Espresso runs (`window_animation_scale`, `transition_animation_scale`, `animator_duration_scale` = `0`).
- Wait times in tests account for async UI processing where idling resources are not available.
- SettingsActivity tests are active and passing for browser conversion defaults. Instagram proxy selection coverage moved to `MainActivityProxyLabelTest` + `ShareActivityProxyLabelTest` after v1.5.1 removed the Settings entry.
- All core v1.4.9 browser-mode fixes and v1.4.8 Instagram proxy behavior are covered by active tests.
- Bidirectional URL conversions are comprehensively tested.
